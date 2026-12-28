package com.galen.arachnid.frontier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class SqliteFrontierTest {
    private static final URI SEED = URI.create("http://example.com/");
    private static final PageRecord PAGE = PageRecord.unparsed(200, "text/html", null);

    @TempDir
    Path directory;

    @Test
    void queuesTheSeed() {
        try (Frontier frontier = create(3, 10)) {
            assertEquals(List.of(new Link(SEED, 0)), claim(frontier, 10));
        }
    }

    @Test
    void admitsEachPageOnce() {
        try (Frontier frontier = create(3, 10)) {
            assertEquals(1, frontier.offer(List.of(link("a", 1), link("a#top", 1), link("./a", 2))));
            assertEquals(0, frontier.offer(List.of(link("a", 1), new Link(SEED, 0))));
        }
    }

    @Test
    void skipsLinksThatAreTooDeepOrNotCrawlable() {
        try (Frontier frontier = create(1, 10)) {
            Link mail = new Link(URI.create("mailto:a@example.com"), 1);

            assertEquals(1, frontier.offer(List.of(link("a", 1), link("b", 2), mail)));
        }
    }

    @Test
    void claimsShallowestFirst() {
        try (Frontier frontier = create(5, 10)) {
            frontier.offer(List.of(link("deep", 3), link("near", 1), link("middle", 2)));

            assertEquals(
                    List.of(new Link(SEED, 0), link("near", 1), link("middle", 2), link("deep", 3)),
                    claim(frontier, 10));
        }
    }

    @Test
    void keepsTheShortestDepthOfAWaitingPage() {
        try (Frontier frontier = create(5, 2)) {
            frontier.offer(List.of(link("a", 4)));
            frontier.offer(List.of(link("a", 1)));

            assertEquals(List.of(new Link(SEED, 0), link("a", 1)), claim(frontier, 10));
        }
    }

    @Test
    void onlyFinishesClaimedPages() {
        try (Frontier frontier = create(3, 10)) {
            frontier.complete(SEED, PAGE, List.of());
            assertEquals(new FrontierStats(1, 0, 0, 0), frontier.stats());

            frontier.claim(1);
            frontier.complete(SEED, PAGE, List.of());
            frontier.fail(SEED, "gone");
            assertEquals(new FrontierStats(0, 0, 1, 0), frontier.stats());
        }
    }

    @Test
    void queuesTheLinksOfACompletedPage() {
        try (Frontier frontier = create(3, 10)) {
            frontier.complete(SEED, PAGE, List.of(link("ignored", 1)));
            assertEquals(1, frontier.stats().pending());

            frontier.claim(1);
            frontier.complete(SEED, PAGE, List.of(link("a", 1), new Link(SEED, 1)));
            assertEquals(new FrontierStats(1, 0, 1, 0), frontier.stats());
        }
    }

    @Test
    void holdsBackRetriesUntilTheyAreDue() {
        try (Frontier frontier = create(3, 10)) {
            Instant later = Instant.ofEpochMilli(System.currentTimeMillis() + 60_000);
            frontier.claim(1);
            assertEquals(Optional.empty(), frontier.nextDue());

            frontier.retry(SEED, later);
            assertEquals(List.of(), frontier.claim(1));
            assertEquals(Optional.of(later), frontier.nextDue());
        }
    }

    @Test
    void countsAttemptsButNotInterruptedOnes() {
        try (Frontier frontier = create(3, 10)) {
            assertEquals(List.of(new Claim(new Link(SEED, 0), 1)), frontier.claim(1));
            frontier.retry(SEED, Instant.EPOCH);
            assertEquals(List.of(new Claim(new Link(SEED, 0), 2)), frontier.claim(1));
        }
        try (Frontier resumed = SqliteFrontier.open(file())) {
            assertEquals(List.of(new Claim(new Link(SEED, 0), 2)), resumed.claim(1));
        }
    }

    @Test
    void resumesUnfinishedWork() {
        try (Frontier frontier = create(3, 10)) {
            frontier.offer(List.of(link("done", 1), link("failed", 1), link("interrupted", 1)));
            frontier.claim(4);
            frontier.complete(link("done", 1).url(), PAGE, List.of());
            frontier.fail(link("failed", 1).url(), "gone");
        }

        try (Frontier resumed = SqliteFrontier.open(file())) {
            assertEquals(new FrontierStats(2, 0, 1, 1), resumed.stats());
            assertEquals(List.of(new Link(SEED, 0), link("interrupted", 1)), claim(resumed, 10));
        }
    }

    @Test
    void keepsLimitsAcrossRuns() {
        try (Frontier frontier = create(1, 3)) {
            assertEquals(1, frontier.offer(List.of(link("a", 1))));
        }

        try (Frontier resumed = SqliteFrontier.open(file())) {
            assertEquals(new FrontierConfig(SEED, 1, 3), resumed.config());
            assertEquals(1, resumed.offer(List.of(link("too-deep", 2), link("b", 1), link("c", 1))));
            assertEquals(3, resumed.stats().pending());
        }
    }

    @Test
    void refusesToOverwriteOrOpenTwice() {
        try (Frontier frontier = create(3, 10)) {
            assertThrows(FrontierException.class, () -> create(3, 10));
            assertThrows(FrontierException.class, () -> SqliteFrontier.open(file()));
            assertEquals(1, frontier.stats().pending());
        }
        assertThrows(FrontierException.class, () -> SqliteFrontier.open(directory.resolve("missing.db")));
    }

    @Test
    void givesConcurrentWorkersDifferentPages() throws Exception {
        try (Frontier frontier = create(1, 1_000);
                ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            frontier.offer(links(999));
            Callable<List<URI>> worker = () -> {
                List<URI> seen = new ArrayList<>();
                List<Link> batch = claim(frontier, 7);
                while (!batch.isEmpty()) {
                    for (Link claimed : batch) {
                        frontier.complete(claimed.url(), PAGE, List.of());
                        seen.add(claimed.url());
                    }
                    batch = claim(frontier, 7);
                }
                return seen;
            };

            List<URI> all = new ArrayList<>();
            for (Future<List<URI>> result : threads.invokeAll(java.util.Collections.nCopies(16, worker))) {
                all.addAll(result.get());
            }

            Set<URI> distinct = new HashSet<>(all);
            assertEquals(1_000, all.size());
            assertEquals(1_000, distinct.size());
            assertEquals(new FrontierStats(0, 0, 1_000, 0), frontier.stats());
        }
    }

    @Test
    void queuesALargeBatchQuickly() {
        try (Frontier frontier = create(1, 20_000)) {
            assertEquals(10_000, frontier.offer(links(10_000)));
        }
    }

    private static List<Link> claim(Frontier frontier, int max) {
        return frontier.claim(max).stream().map(Claim::link).toList();
    }

    private Path file() {
        return directory.resolve("crawl.db");
    }

    private Frontier create(int maxDepth, int maxPages) {
        return SqliteFrontier.create(file(), new FrontierConfig(SEED, maxDepth, maxPages));
    }

    private static Link link(String path, int depth) {
        return new Link(URI.create(SEED + path), depth);
    }

    private static List<Link> links(int count) {
        return IntStream.range(0, count).mapToObj(i -> link("page" + i, 1)).toList();
    }
}
