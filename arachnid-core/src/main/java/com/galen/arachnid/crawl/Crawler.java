package com.galen.arachnid.crawl;

import com.galen.arachnid.fetch.ContentType;
import com.galen.arachnid.fetch.FetchFailure;
import com.galen.arachnid.fetch.FetchSuccess;
import com.galen.arachnid.fetch.Fetcher;
import com.galen.arachnid.frontier.Claim;
import com.galen.arachnid.frontier.CrawlScope;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.FrontierStats;
import com.galen.arachnid.frontier.Link;
import com.galen.arachnid.frontier.PageRecord;
import com.galen.arachnid.frontier.UrlNormalizer;
import com.galen.arachnid.parse.HtmlParser;
import com.galen.arachnid.parse.ParsedPage;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Crawls one site until its frontier is empty. The thread that calls {@link #run()} hands out pages, and each page is
 * fetched, parsed and saved on its own virtual thread.
 *
 * <p>A crawl covers a single site, so there is one schedule: when the server asks to slow down, everything waits.
 */
public final class Crawler {
    private static final int MAX_SITEMAPS = 200;
    static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    private static final Set<Integer> OVERLOADED = Set.of(429, 503);
    static final Set<Integer> TEMPORARY = Set.of(429, 500, 502, 503, 504);

    private final Frontier frontier;
    private final Fetcher fetcher;
    private final CrawlOptions options;
    private final CrawlScope scope;
    private final RobotsFiles robots;

    /** Guards the fields below. */
    private final ReentrantLock lock = new ReentrantLock();

    private final Condition changed = lock.newCondition();
    private int active;
    private long finished;
    private boolean stopped;
    private Instant nextStart = Instant.EPOCH;
    private Throwable error;

    public Crawler(Frontier frontier, Fetcher fetcher, CrawlOptions options) {
        this.frontier = frontier;
        this.fetcher = fetcher;
        this.options = options;
        this.scope = CrawlScope.of(frontier.config().seed());
        this.robots = new RobotsFiles(fetcher, options);
    }

    /**
     * Crawls until nothing is left or {@link #stop()} is called, then waits for the pages being fetched. Can only be
     * called once.
     */
    public void run() throws InterruptedException {
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                RobotsFiles.Entry robotsFile = robots.get(frontier.config().seed());
                RobotsRules rules = robotsFile.rules();
                Duration delay = max(options.delay(), min(rules.crawlDelay(), options.maxRetryDelay()));
                if (robotsFile.problem() == null) {
                    readSitemaps(rules, delay);
                }
                dispatch(workers, delay);
            } catch (InterruptedException | RuntimeException e) {
                workers.shutdownNow();
                throw e;
            }
        }
        lock.lock();
        try {
            if (error != null) {
                throw new IllegalStateException("The crawl stopped because of an error: " + error.getMessage(), error);
            }
        } finally {
            lock.unlock();
        }
    }

    /** Starts no more pages. Safe to call from any thread. */
    public void stop() {
        lock.lock();
        try {
            stopped = true;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void dispatch(ExecutorService workers, Duration delay) throws InterruptedException {
        while (true) {
            int free;
            long finishedBefore;
            lock.lock();
            try {
                while (!stopped && (active >= options.concurrency() || nextStart.isAfter(Instant.now()))) {
                    if (active >= options.concurrency()) {
                        changed.await();
                    } else {
                        awaitUntil(nextStart);
                    }
                }
                if (stopped) {
                    return;
                }
                // With a delay, only one page may start now.
                free = delay.isZero() ? options.concurrency() - active : 1;
                finishedBefore = finished;
            } finally {
                lock.unlock();
            }

            List<Claim> claims = frontier.claim(free);
            if (claims.isEmpty()) {
                if (!awaitWork(finishedBefore)) {
                    return;
                }
                continue;
            }

            lock.lock();
            try {
                active += claims.size();
                nextStart = max(nextStart, Instant.now().plus(delay));
            } finally {
                lock.unlock();
            }
            for (Claim claim : claims) {
                workers.execute(() -> work(claim));
            }
        }
    }

    /** Waits until there may be something to claim. Returns false if the crawl is finished. */
    private boolean awaitWork(long finishedBefore) throws InterruptedException {
        Optional<Instant> due = frontier.nextDue();
        lock.lock();
        try {
            // A page that finished since the claim may have queued links.
            if (finished != finishedBefore) {
                return true;
            }
            if (due.isPresent()) {
                awaitUntil(due.get());
            } else if (active > 0) {
                changed.await();
            } else {
                return false;
            }
            return true;
        } finally {
            lock.unlock();
        }
    }

    private void awaitUntil(Instant time) throws InterruptedException {
        // Rounded up, so the wait does not end just before the time is reached.
        long millis = Duration.between(Instant.now(), time).toMillis() + 1;
        if (millis > 0) {
            changed.await(millis, TimeUnit.MILLISECONDS);
        }
    }

    private void work(Claim claim) {
        Throwable failure = null;
        try {
            crawl(claim);
        } catch (InterruptedException e) {
            // The page stays in progress, so that resuming fetches it again.
            Thread.currentThread().interrupt();
        } catch (Throwable e) {
            // Bad pages are handled in crawl(), so this is something like a full disk. The crawl cannot go on.
            failure = e;
        }
        lock.lock();
        try {
            active--;
            finished++;
            if (failure != null) {
                stopped = true;
                if (error == null) {
                    error = failure;
                }
            }
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private void crawl(Claim claim) throws InterruptedException {
        URI url = claim.link().url();
        RobotsFiles.Entry robotsFile = robots.get(url);
        if (robotsFile.problem() != null) {
            frontier.fail(url, robotsFile.problem());
            return;
        }
        if (!robotsFile.rules().allows(url)) {
            frontier.fail(url, "Blocked by robots.txt");
            return;
        }
        switch (fetcher.fetch(url)) {
            case FetchFailure failure -> {
                switch (failure.kind()) {
                    // Left in progress, so that resuming fetches it again.
                    case INTERRUPTED -> {}
                    case INVALID_URL, UNSUPPORTED_SCHEME -> frontier.fail(url, failure.message());
                    case CONNECT_TIMEOUT, RESPONSE_TIMEOUT, IO -> retry(claim, failure.message(), backoff(claim));
                }
            }
            case FetchSuccess response
            when TEMPORARY.contains(response.statusCode()) -> {
                Duration delay = backoff(claim);
                if (response.retryAfter() != null && response.retryAfter().compareTo(delay) > 0) {
                    delay = min(response.retryAfter(), options.maxRetryDelay());
                }
                if (OVERLOADED.contains(response.statusCode())) {
                    pause(delay);
                }
                retry(claim, "HTTP " + response.statusCode(), delay);
            }
            case FetchSuccess response -> save(claim.link(), response);
        }
    }

    private void save(Link link, FetchSuccess response) throws InterruptedException {
        int status = response.statusCode();
        if (REDIRECTS.contains(status) && response.location() != null) {
            // The target is a page of its own, at the same depth, so it is fetched and saved once however it is
            // reached.
            URI target = response.location();
            List<Link> next = crawlable(normalize(List.of(target)), link.depth());
            frontier.complete(link.url(), PageRecord.unparsed(status, response.contentType(), target), next);
            return;
        }
        if (status < 200 || status > 299 || !ContentType.isHtml(response.contentType())) {
            frontier.complete(link.url(), PageRecord.unparsed(status, response.contentType(), null), List.of());
            return;
        }

        ParsedPage page;
        try {
            page = HtmlParser.parse(link.url(), response.body(), ContentType.charset(response.contentType()));
        } catch (RuntimeException e) {
            frontier.fail(link.url(), "Cannot parse the page: " + e);
            return;
        }
        List<Link> discovered = page.noFollow() ? List.of() : crawlable(page.links(), link.depth() + 1);
        PageRecord record = new PageRecord(
                status,
                response.contentType(),
                null,
                page.title(),
                page.description(),
                page.canonical(),
                page.noIndex(),
                response.truncated(),
                page.links());
        frontier.complete(link.url(), record, discovered);
    }

    /**
     * Drops the links that lead off the site or that robots.txt blocks, so they do not use up the page limit.
     *
     * @param urls normalized URLs
     */
    private List<Link> crawlable(List<URI> urls, int depth) throws InterruptedException {
        List<Link> links = new ArrayList<>();
        // Saves loading robots.txt files for links that are too deep to be queued.
        if (depth > frontier.config().maxDepth()) {
            return links;
        }
        for (URI url : urls) {
            if (scope.allowsNormalized(url) && robots.get(url).rules().allows(url)) {
                links.add(new Link(url, depth));
            }
        }
        return links;
    }

    private static List<URI> normalize(List<URI> urls) {
        return urls.stream()
                .map(UrlNormalizer::normalize)
                .flatMap(Optional::stream)
                .toList();
    }

    /** Queues the pages listed in the sitemaps, as if the seed linked to them. Broken sitemaps are skipped. */
    private void readSitemaps(RobotsRules rules, Duration delay) throws InterruptedException {
        FrontierConfig limits = frontier.config();
        if (!options.sitemaps() || limits.maxDepth() == 0 || frontier.sitemapsRead()) {
            return;
        }
        Deque<URI> waiting = new ArrayDeque<>(
                rules.sitemaps().isEmpty() ? List.of(limits.seed().resolve("/sitemap.xml")) : rules.sitemaps());
        Set<URI> seen = new HashSet<>();
        while (!waiting.isEmpty() && seen.size() < MAX_SITEMAPS && !isStopped()) {
            URI url = waiting.poll();
            if (!scope.allows(url) || !seen.add(url)) {
                continue;
            }
            Thread.sleep(delay);
            if (fetcher.fetchFile(url, Sitemap.MAX_BYTES) instanceof FetchSuccess file) {
                if (REDIRECTS.contains(file.statusCode()) && file.location() != null) {
                    waiting.addFirst(file.location());
                }
                Sitemap sitemap = Sitemap.parse(file.body());
                waiting.addAll(sitemap.sitemaps());
                frontier.offer(crawlable(normalize(sitemap.pages()), 1));
            }
            if (Thread.interrupted()) {
                throw new InterruptedException();
            }
            FrontierStats stats = frontier.stats();
            if (stats.total() >= limits.maxPages()) {
                break;
            }
        }
        if (!isStopped()) {
            frontier.markSitemapsRead();
        }
    }

    private boolean isStopped() {
        lock.lock();
        try {
            return stopped;
        } finally {
            lock.unlock();
        }
    }

    private void retry(Claim claim, String reason, Duration delay) {
        if (claim.attempt() >= options.maxAttempts()) {
            frontier.fail(claim.link().url(), reason);
        } else {
            frontier.retry(claim.link().url(), Instant.now().plus(delay));
        }
    }

    /** Doubles with each attempt. The random part keeps pages that failed together from retrying together. */
    private Duration backoff(Claim claim) {
        double factor =
                Math.pow(2, claim.attempt() - 1) * ThreadLocalRandom.current().nextDouble(1, 1.5);
        double millis = Math.min(
                options.retryDelay().toMillis() * factor,
                options.maxRetryDelay().toMillis());
        return Duration.ofMillis((long) millis);
    }

    private void pause(Duration delay) {
        Instant until = Instant.now().plus(delay);
        lock.lock();
        try {
            nextStart = max(nextStart, until);
        } finally {
            lock.unlock();
        }
    }

    private static <T extends Comparable<? super T>> T min(T a, T b) {
        return a.compareTo(b) <= 0 ? a : b;
    }

    private static <T extends Comparable<? super T>> T max(T a, T b) {
        return a.compareTo(b) >= 0 ? a : b;
    }
}
