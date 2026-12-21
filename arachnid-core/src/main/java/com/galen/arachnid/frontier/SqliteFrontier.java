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
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * A {@link Frontier} stored in one SQLite file, so a crawl can be resumed. One connection is shared, and the
 * synchronized methods serialize access to it.
 */
public final class SqliteFrontier implements Frontier {
    private static final int SCHEMA_VERSION = 1;

    private final FileChannel lockFile;
    private final Connection connection;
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
                        admitted INTEGER NOT NULL
                    )""");
            statement.execute("""
                    CREATE TABLE frontier (
                        id INTEGER PRIMARY KEY,
                        url TEXT NOT NULL UNIQUE,
                        host TEXT NOT NULL,
                        depth INTEGER NOT NULL,
                        state TEXT NOT NULL DEFAULT 'pending',
                        attempts INTEGER NOT NULL DEFAULT 0
                    )""");
            statement.execute("CREATE INDEX frontier_queue ON frontier (state, depth, id)");
            statement.execute("PRAGMA user_version = " + SCHEMA_VERSION);
        }
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO crawl VALUES (?, ?, ?, 0)")) {
            insert.setString(1, newConfig.seed().toString());
            insert.setInt(2, newConfig.maxDepth());
            insert.setInt(3, newConfig.maxPages());
            insert.executeUpdate();
        }
        config = newConfig;
        // offer() commits, so the schema, the limits and the seed are saved together.
        offer(List.of(new Link(newConfig.seed(), 0)));
    }

    private synchronized void resume() throws SQLException {
        try (Statement statement = connection.createStatement()) {
            try (ResultSet version = statement.executeQuery("PRAGMA user_version")) {
                if (!version.next() || version.getInt(1) != SCHEMA_VERSION) {
                    throw new FrontierException("Not a crawl file, or made by a different version");
                }
            }
            try (ResultSet row = statement.executeQuery("SELECT seed, max_depth, max_pages FROM crawl")) {
                row.next();
                config = new FrontierConfig(URI.create(row.getString(1)), row.getInt(2), row.getInt(3));
            }
            statement.executeUpdate("UPDATE frontier SET state = 'pending' WHERE state = 'in_progress'");
        }
        connection.commit();
    }

    @Override
    public synchronized int offer(Collection<Link> links) {
        return inTransaction(() -> {
            int admitted = admitted();
            int added = 0;
            try (PreparedStatement insert = connection.prepareStatement(
                            "INSERT OR IGNORE INTO frontier (url, host, depth) VALUES (?, ?, ?)");
                    PreparedStatement shorten = connection.prepareStatement(
                            "UPDATE frontier SET depth = ? WHERE url = ? AND depth > ? AND state = 'pending'")) {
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
                        added += insert.executeUpdate();
                    }
                    // A shorter route to a waiting page lets more of its links fit within maxDepth.
                    shorten.setInt(1, link.depth());
                    shorten.setString(2, text);
                    shorten.setInt(3, link.depth());
                    shorten.executeUpdate();
                }
            }
            try (PreparedStatement update = connection.prepareStatement("UPDATE crawl SET admitted = ?")) {
                update.setInt(1, admitted + added);
                update.executeUpdate();
            }
            return added;
        });
    }

    private int admitted() throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("SELECT admitted FROM crawl")) {
            row.next();
            return row.getInt(1);
        }
    }

    @Override
    public synchronized List<Link> claim(int max) {
        if (max < 0) {
            throw new IllegalArgumentException("max must be 0 or more");
        }
        return inTransaction(() -> {
            List<Link> links = new ArrayList<>();
            try (PreparedStatement select = connection.prepareStatement(
                    "SELECT url, depth FROM frontier WHERE state = 'pending' ORDER BY depth, id LIMIT ?")) {
                select.setInt(1, max);
                try (ResultSet rows = select.executeQuery()) {
                    while (rows.next()) {
                        links.add(new Link(URI.create(rows.getString(1)), rows.getInt(2)));
                    }
                }
            }
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE frontier SET state = 'in_progress', attempts = attempts + 1 WHERE url = ?")) {
                for (Link link : links) {
                    update.setString(1, link.url().toString());
                    update.executeUpdate();
                }
            }
            return List.copyOf(links);
        });
    }

    @Override
    public synchronized void complete(URI url) {
        finish(url, "done");
    }

    @Override
    public synchronized void fail(URI url) {
        finish(url, "failed");
    }

    private void finish(URI url, String state) {
        String text = UrlNormalizer.normalize(url).orElse(url).toString();
        inTransaction(() -> {
            try (PreparedStatement update = connection.prepareStatement(
                    "UPDATE frontier SET state = ? WHERE url = ? AND state = 'in_progress'")) {
                update.setString(1, state);
                update.setString(2, text);
                return update.executeUpdate();
            }
        });
    }

    @Override
    public synchronized FrontierStats stats() {
        return inTransaction(() -> {
            try (Statement statement = connection.createStatement();
                    ResultSet row = statement.executeQuery("""
                            SELECT count(*) FILTER (WHERE state = 'pending'),
                                   count(*) FILTER (WHERE state = 'in_progress'),
                                   count(*) FILTER (WHERE state = 'done'),
                                   count(*) FILTER (WHERE state = 'failed')
                            FROM frontier""")) {
                row.next();
                return new FrontierStats(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4));
            }
        });
    }

    @Override
    public synchronized FrontierConfig config() {
        return config;
    }

    @Override
    public synchronized void close() {
        try (lockFile) {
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
