package com.galen.arachnid.frontier;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a crawl file without changing it. Also works while the crawl is running. */
public final class CrawlReader implements AutoCloseable {
    private final Connection connection;

    private CrawlReader(Connection connection) {
        this.connection = connection;
    }

    /** Receives pages one at a time, so that a large crawl does not have to fit in memory. */
    public interface PageConsumer {
        void accept(CrawledPage page) throws IOException;
    }

    public static CrawlReader open(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new FrontierException("No crawl found at " + file);
        }
        CrawlReader reader = null;
        try {
            reader = new CrawlReader(DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath()));
            try (Statement statement = reader.connection.createStatement()) {
                statement.execute("PRAGMA query_only = true");
                SqliteFrontier.checkVersion(statement);
            }
            return reader;
        } catch (SQLException | FrontierException e) {
            if (reader != null) {
                reader.close();
            }
            throw new FrontierException("Cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    public FrontierConfig config() {
        try (Statement statement = connection.createStatement()) {
            return SqliteFrontier.readConfig(statement);
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    public FrontierStats stats() {
        try (Statement statement = connection.createStatement()) {
            return SqliteFrontier.readStats(statement);
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    /** How many pages failed for each reason, most common first. */
    public Map<String, Integer> failures() {
        Map<String, Integer> failures = new LinkedHashMap<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT error, count(*) FROM frontier WHERE state = 'failed'"
                        + " GROUP BY error ORDER BY count(*) DESC, error")) {
            while (rows.next()) {
                failures.put(rows.getString(1), rows.getInt(2));
            }
            return failures;
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    /** Passes on every page that is done or failed, in the order they were found. */
    public void forEachPage(PageConsumer consumer) throws IOException {
        try (Statement statement = connection.createStatement();
                ResultSet row = statement.executeQuery("""
                        SELECT url, depth, error, page.* FROM frontier LEFT JOIN page USING (id)
                        WHERE state IN ('done', 'failed') ORDER BY frontier.id""")) {
            while (row.next()) {
                boolean failed = row.getString("error") != null;
                consumer.accept(new CrawledPage(
                        URI.create(row.getString("url")),
                        row.getInt("depth"),
                        failed ? null : page(row),
                        row.getString("error")));
            }
        } catch (SQLException e) {
            throw failure(e);
        }
    }

    private static PageRecord page(ResultSet row) throws SQLException {
        String links = row.getString("links");
        return new PageRecord(
                row.getInt("status"),
                row.getString("content_type"),
                url(row.getString("redirect")),
                row.getString("title"),
                row.getString("description"),
                url(row.getString("canonical")),
                row.getBoolean("no_index"),
                row.getBoolean("truncated"),
                links.isEmpty() ? List.of() : links.lines().map(URI::create).toList());
    }

    private static URI url(String text) {
        return text == null ? null : URI.create(text);
    }

    private static FrontierException failure(SQLException e) {
        return new FrontierException("Cannot read the crawl: " + e.getMessage(), e);
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw failure(e);
        }
    }
}
