package com.galen.arachnid.frontier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CrawlReaderTest {
    private static final URI SEED = URI.create("https://example.com/");
    private static final URI BROKEN = URI.create("https://example.com/broken");
    private static final PageRecord PAGE = new PageRecord(
            200,
            "text/html",
            null,
            "Home",
            "About",
            SEED,
            true,
            true,
            List.of(BROKEN, URI.create("https://other.com/")));

    @TempDir
    Path directory;

    @Test
    void readsARunningCrawl() throws IOException {
        try (SqliteFrontier frontier = SqliteFrontier.create(file(), new FrontierConfig(SEED, 3, 10))) {
            frontier.offer(List.of(new Link(BROKEN, 1), new Link(SEED.resolve("/waiting"), 1)));
            frontier.claim(2);
            frontier.complete(SEED, PAGE, List.of());
            frontier.fail(BROKEN, "HTTP 503");

            try (CrawlReader reader = CrawlReader.open(file())) {
                List<CrawledPage> pages = new ArrayList<>();
                reader.forEachPage(pages::add);

                assertEquals(
                        List.of(new CrawledPage(SEED, 0, PAGE, null), new CrawledPage(BROKEN, 1, null, "HTTP 503")),
                        pages);
                assertEquals(frontier.stats(), reader.stats());
                assertEquals(frontier.config(), reader.config());
                assertEquals(Map.of("HTTP 503", 1), reader.failures());
            }
        }
    }

    @Test
    void requeuesFailedPages() {
        try (SqliteFrontier frontier = SqliteFrontier.create(file(), new FrontierConfig(SEED, 3, 10))) {
            frontier.claim(1);
            frontier.fail(SEED, "HTTP 503");

            assertEquals(1, frontier.requeueFailed());
            assertEquals(List.of(new Claim(new Link(SEED, 0), 1)), frontier.claim(1));
        }
    }

    @Test
    void refusesOtherFiles() throws IOException {
        assertThrows(FrontierException.class, () -> CrawlReader.open(file()));
        Files.writeString(file(), "This is not a database, but it is long enough to look like one. ".repeat(20));
        assertThrows(FrontierException.class, () -> CrawlReader.open(file()));
    }

    private Path file() {
        return directory.resolve("crawl.db");
    }
}
