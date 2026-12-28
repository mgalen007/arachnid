package com.galen.arachnid.frontier;

import java.io.IOException;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * A {@link Frontier} stored in one SQLite file, so a crawl can be resumed. One connection is shared, and the
 * synchronized methods serialize access to it.
 */
public final class SqliteFrontier implements Frontier {
    private static final int SCHEMA_VERSION = 3;

    private final FileChannel lockFile;
    private final Connection connection;
    private final Map<String, PreparedStatement> statements = new HashMap<>();
    private FrontierConfig config;

    private SqliteFrontier(FileChannel lockFile, Connection connection) {
        this.lockFile = lockFile;
        this.connection = connection;
    }

    /** Starts a new crawl with the seed queued. Fails if the file already exists. */
    public static SqliteFrontier create(Path file, FrontierConfig config) {
        URI seed = UrlNormalizer.normalize(config.seed())
                .orElseThrow(() -> new IllegalArgumentException("Seed is not a crawlable URL: " + config.seed()));
        try {
            Files.createFile(file);
        } catch (IOException e) {
            throw new FrontierException("Cannot create " + file, e);
        }

        SqliteFrontier frontier = connect(file);
        try {
            frontier.initialize(new FrontierConfig(seed, config.maxDepth(), config.maxPages()));
            return frontier;
        } catch (SQLException e) {
            frontier.close();
            throw new FrontierException("Cannot initialize " + file, e);
        }
    }

    /** Reopens a crawl. URLs that were in progress when it stopped become pending again. */
    public static SqliteFrontier open(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new FrontierException("No crawl found at " + file);
        }
        SqliteFrontier frontier = connect(file);
        try {
            frontier.resume();
            return frontier;
        } catch (SQLException | FrontierException e) {
            frontier.close();
            throw new FrontierException("Cannot resume " + file + ": " + e.getMessage(), e);
        }
    }

    /** Locks the crawl first, so a second run cannot reset the URLs another run is working on. */
    private static SqliteFrontier connect(Path file) {
        Path absolute = file.toAbsolutePath();
        FileChannel lockFile = null;
        try {
            lockFile =
                    FileChannel.open(Path.of(absolute + ".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            FileLock lock = lockFile.tryLock();
            if (lock == null) {
                throw new FrontierException("Crawl is already open: " + file);
            }
            Connection connection = DriverManager.getConnection("jdbc:sqlite:" + absolute);
            try (Statement statement = connection.createStatement()) {
                statement.execute("PRAGMA journal_mode=WAL");
                statement.execute("PRAGMA synchronous=NORMAL");
            }
            connection.setAutoCommit(false);
            return new SqliteFrontier(lockFile, connection);
        } catch (OverlappingFileLockException e) {
            closeQuietly(lockFile, e);
            throw new FrontierException("Crawl is already open: " + file, e);
        } catch (FrontierException e) {
            closeQuietly(lockFile, e);
            throw e;
        } catch (IOException | SQLException e) {
            closeQuietly(lockFile, e);
            throw new FrontierException("Cannot open " + file + ": " + e.getMessage(), e);
        }
    }

    private static void closeQuietly(FileChannel channel, Exception cause) {
        if (channel == null) {
            return;
        }
        try {
            channel.close();
        } catch (IOException e) {
            cause.addSuppressed(e);
        }
    }

    private synchronized void initialize(FrontierConfig newConfig) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE crawl (
                        seed TEXT NOT NULL,
                        max_depth INTEGER NOT NULL,
                        max_pages INTEGER NOT NULL,
                        admitted INTEGER NOT NULL,
                        sitemaps_read INTEGER NOT NULL DEFAULT 0
                    )""");
            statement.execute("""
                    CREATE TABLE frontier (
                        id INTEGER PRIMARY KEY,
                        url TEXT NOT NULL UNIQUE,
                        host TEXT NOT NULL,
                        depth INTEGER NOT NULL,
                        state TEXT NOT NULL DEFAULT 'pending',
                        attempts INTEGER NOT NULL DEFAULT 0,
                        due INTEGER NOT NULL DEFAULT 0,
                        error TEXT
                    )""");
            statement.execute("""
                    CREATE TABLE page (
                        id INTEGER PRIMARY KEY REFERENCES frontier (id),
                        status INTEGER NOT NULL,
                        content_type TEXT,
                        redirect TEXT,
                        title TEXT,
                        description TEXT,
                        canonical TEXT,
                        no_index INTEGER NOT NULL,
                        truncated INTEGER NOT NULL,
                        links TEXT NOT NULL
                    )""");
            statement.execute("CREATE INDEX frontier_queue ON frontier (state, depth, id)");
            statement.execute("PRAGMA user_version = " + SCHEMA_VERSION);
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "INSERT INTO crawl (seed, max_depth, max_pages, admitted) VALUES (?, ?, ?, 0)")) {
            insert.setString(1, newConfig.seed().toString());
            insert.setInt(2, newConfig.maxDepth());
            insert.setInt(3, newConfig.maxPages());
            insert.executeUpdate();
        }
        config = newConfig;
        // offer() commits, so the schema, the limits and the seed are saved together.
        offer(List.of(new Link(newConfig.seed(), 0)));
    }

    static void checkVersion(Statement statement) throws SQLException {
        try (ResultSet version = statement.executeQuery("PRAGMA user_version")) {
            if (!version.next() || version.getInt(1) != SCHEMA_VERSION) {
                throw new FrontierException("Not a crawl file, or made by a different version");
            }
        }
    }

    static FrontierConfig readConfig(Statement statement) throws SQLException {
        try (ResultSet row = statement.executeQuery("SELECT seed, max_depth, max_pages FROM crawl")) {
            row.next();
            return new FrontierConfig(URI.create(row.getString(1)), row.getInt(2), row.getInt(3));
        }
    }

    private synchronized void resume() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            checkVersion(statement);
            config = readConfig(statement);
            // The interrupted fetch does not count as an attempt.
            statement.executeUpdate(
                    "UPDATE frontier SET state = 'pending', attempts = attempts - 1" + " WHERE state = 'in_progress'");
        }
        connection.commit();
    }

    @Override
    public synchronized int offer(Collection<Link> links) {
        return inTransaction(() -> admit(links));
    }

    /** Compiles each statement once. The caller must not close it. */
    private PreparedStatement prepared(String sql) throws SQLException {
        PreparedStatement statement = statements.get(sql);
        if (statement == null) {
            statement = connection.prepareStatement(sql);
            statements.put(sql, statement);
        }
        return statement;
    }

    private int admit(Collection<Link> links) throws SQLException {
        int admitted = admitted();
        int added = 0;
        PreparedStatement insert = prepared("INSERT OR IGNORE INTO frontier (url, host, depth) VALUES (?, ?, ?)");
        PreparedStatement shorten =
                prepared("UPDATE frontier SET depth = ? WHERE url = ? AND depth > ? AND state = 'pending'");
        for (Link link : links) {
            Optional<URI> url = UrlNormalizer.normalize(link.url());
            if (url.isEmpty() || link.depth() < 0 || link.depth() > config.maxDepth()) {
                continue;
            }
            String text = url.get().toString();
            if (admitted + added < config.maxPages()) {
                insert.setString(1, text);
                insert.setString(2, url.get().getHost());
                insert.setInt(3, link.depth());
                if (insert.executeUpdate() > 0) {
                    added++;
                    continue;
                }
            }
            // A shorter route to a waiting page lets more of its links fit within maxDepth.
            shorten.setInt(1, link.depth());
            shorten.setString(2, text);
            shorten.setInt(3, link.depth());
            shorten.executeUpdate();
        }
        PreparedStatement update = prepared("UPDATE crawl SET admitted = ?");
        update.setInt(1, admitted + added);
        update.executeUpdate();
        return added;
    }

    private int admitted() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT admitted FROM crawl")) {
            row.next();
            return row.getInt(1);
        }
    }

    @Override
    public synchronized List<Claim> claim(int max) {
        if (max < 0) {
            throw new IllegalArgumentException("max must be 0 or more");
        }
        return inTransaction(() -> {
            List<Claim> claims = new ArrayList<>();
            PreparedStatement select = prepared("SELECT url, depth, attempts FROM frontier"
                    + " WHERE state = 'pending' AND due <= ? ORDER BY depth, id LIMIT ?");
            select.setLong(1, System.currentTimeMillis());
            select.setInt(2, max);
            try (ResultSet rows = select.executeQuery()) {
                while (rows.next()) {
                    Link link = new Link(URI.create(rows.getString(1)), rows.getInt(2));
                    claims.add(new Claim(link, rows.getInt(3) + 1));
                }
            }
            PreparedStatement update =
                    prepared("UPDATE frontier SET state = 'in_progress', attempts = attempts + 1 WHERE url = ?");
            for (Claim claim : claims) {
                update.setString(1, claim.link().url().toString());
                update.executeUpdate();
            }
            return List.copyOf(claims);
        });
    }

    @Override
    public synchronized void complete(URI url, PageRecord page, Collection<Link> discovered) {
        inTransaction(() -> {
            if (!release(url, "done", 0, null)) {
                return false;
            }
            PreparedStatement insert =
                    prepared("INSERT INTO page SELECT id, ?, ?, ?, ?, ?, ?, ?, ?, ? FROM frontier WHERE url = ?");
            insert.setInt(1, page.status());
            insert.setString(2, page.contentType());
            insert.setString(3, text(page.redirect()));
            insert.setString(4, page.title());
            insert.setString(5, page.description());
            insert.setString(6, text(page.canonical()));
            insert.setBoolean(7, page.noIndex());
            insert.setBoolean(8, page.truncated());
            // A URI cannot contain a line break.
            insert.setString(9, page.links().stream().map(URI::toString).collect(Collectors.joining("\n")));
            insert.setString(10, key(url));
            insert.executeUpdate();
            admit(discovered);
            return true;
        });
    }

    @Override
    public synchronized void fail(URI url, String reason) {
        inTransaction(() -> release(url, "failed", 0, reason));
    }

    @Override
    public synchronized void retry(URI url, Instant due) {
        inTransaction(() -> release(url, "pending", due.toEpochMilli(), null));
    }

    /** Moves a URL out of "in progress". Returns false if it was not in progress. */
    private boolean release(URI url, String state, long due, String error) throws SQLException {
        PreparedStatement update =
                prepared("UPDATE frontier SET state = ?, due = ?, error = ? WHERE url = ? AND state = 'in_progress'");
        update.setString(1, state);
        update.setLong(2, due);
        update.setString(3, error);
        update.setString(4, key(url));
        return update.executeUpdate() > 0;
    }

    private static String key(URI url) {
        return UrlNormalizer.normalize(url).orElse(url).toString();
    }

    private static String text(URI url) {
        return url == null ? null : url.toString();
    }

    @Override
    public synchronized Optional<Instant> nextDue() {
        return inTransaction(() -> {
            try (Statement statement = connection.createStatement();
                    ResultSet row = statement.executeQuery("SELECT min(due) FROM frontier WHERE state = 'pending'")) {
                row.next();
                long due = row.getLong(1);
                return row.wasNull() ? Optional.<Instant>empty() : Optional.of(Instant.ofEpochMilli(due));
            }
        });
    }

    @Override
    public synchronized boolean sitemapsRead() {
        return inTransaction(() -> {
            try (Statement statement = connection.createStatement();
                    ResultSet row = statement.executeQuery("SELECT sitemaps_read FROM crawl")) {
                row.next();
                return row.getBoolean(1);
            }
        });
    }

    @Override
    public synchronized void markSitemapsRead() {
        inTransaction(() -> {
            try (Statement statement = connection.createStatement()) {
                return statement.executeUpdate("UPDATE crawl SET sitemaps_read = 1");
            }
        });
    }

    /**
     * Puts every failed page back in the queue, with a fresh number of attempts.
     *
     * @return how many there were
     */
    public synchronized int requeueFailed() {
        return inTransaction(() -> {
            try (Statement statement = connection.createStatement()) {
                return statement.executeUpdate("UPDATE frontier SET state = 'pending', attempts = 0, error = NULL"
                        + " WHERE state = 'failed'");
            }
        });
    }

    @Override
    public synchronized FrontierStats stats() {
        return inTransaction(() -> {
            try (Statement statement = connection.createStatement()) {
                return readStats(statement);
            }
        });
    }

    static FrontierStats readStats(Statement statement) throws SQLException {
        try (ResultSet row = statement.executeQuery("""
                SELECT count(*) FILTER (WHERE state = 'pending'),
                       count(*) FILTER (WHERE state = 'in_progress'),
                       count(*) FILTER (WHERE state = 'done'),
                       count(*) FILTER (WHERE state = 'failed')
                FROM frontier""")) {
            row.next();
            return new FrontierStats(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4));
        }
    }

    @Override
    public synchronized FrontierConfig config() {
        return config;
    }

    @Override
    public synchronized void close() {
        try (lockFile) {
            for (PreparedStatement statement : statements.values()) {
                statement.close();
            }
            connection.close();
        } catch (SQLException | IOException e) {
            throw new FrontierException("Cannot close the frontier", e);
        }
    }

    private interface Work<T> {
        T run() throws SQLException;
    }

    private <T> T inTransaction(Work<T> work) {
        try {
            T result = work.run();
            connection.commit();
            return result;
        } catch (SQLException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                e.addSuppressed(rollbackFailure);
            }
            throw new FrontierException("Frontier operation failed", e);
        }
    }
}
