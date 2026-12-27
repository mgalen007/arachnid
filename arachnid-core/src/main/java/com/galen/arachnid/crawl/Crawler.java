package com.galen.arachnid.crawl;

import com.galen.arachnid.fetch.FetchFailure;
import com.galen.arachnid.fetch.FetchSuccess;
import com.galen.arachnid.fetch.Fetcher;
import com.galen.arachnid.frontier.Claim;
import com.galen.arachnid.frontier.CrawlScope;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.Link;
import com.galen.arachnid.frontier.PageRecord;
import com.galen.arachnid.parse.HtmlParser;
import com.galen.arachnid.parse.ParsedPage;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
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
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    private static final Set<Integer> OVERLOADED = Set.of(429, 503);
    private static final Set<Integer> TEMPORARY = Set.of(429, 500, 502, 503, 504);

    private final Frontier frontier;
    private final Fetcher fetcher;
    private final CrawlOptions options;
    private final CrawlScope scope;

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
    }

    /**
     * Crawls until nothing is left or {@link #stop()} is called, then waits for the pages being fetched. Can only be
     * called once.
     */
    public void run() throws InterruptedException {
        try (ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor()) {
            try {
                dispatch(workers);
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

    private void dispatch(ExecutorService workers) throws InterruptedException {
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
                free = options.concurrency() - active;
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

    private void crawl(Claim claim) {
        URI url = claim.link().url();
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

    private void save(Link link, FetchSuccess response) {
        int status = response.statusCode();
        if (REDIRECTS.contains(status) && response.location() != null) {
            // The target is a page of its own, at the same depth, so it is fetched and saved once however it is
            // reached.
            URI target = response.location();
            List<Link> next = scope.allows(target) ? List.of(new Link(target, link.depth())) : List.of();
            frontier.complete(link.url(), PageRecord.unparsed(status, response.contentType(), target), next);
            return;
        }
        if (status < 200 || status > 299 || !isHtml(response.contentType())) {
            frontier.complete(link.url(), PageRecord.unparsed(status, response.contentType(), null), List.of());
            return;
        }

        ParsedPage page;
        try {
            page = HtmlParser.parse(link.url(), response.body());
        } catch (RuntimeException e) {
            frontier.fail(link.url(), "Cannot parse the page: " + e);
            return;
        }
        List<Link> discovered = page.noFollow()
                ? List.of()
                : page.links().stream()
                        .filter(scope::allows)
                        .map(url -> new Link(url, link.depth() + 1))
                        .toList();
        PageRecord record = new PageRecord(
                status,
                response.contentType(),
                null,
                page.title(),
                page.description(),
                page.canonical(),
                page.noIndex(),
                page.links());
        frontier.complete(link.url(), record, discovered);
    }

    /** A page without a content type is treated as HTML, as browsers mostly do. */
    private static boolean isHtml(String contentType) {
        if (contentType == null) {
            return true;
        }
        String type = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return type.equals("text/html") || type.equals("application/xhtml+xml");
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
            if (until.isAfter(nextStart)) {
                nextStart = until;
            }
        } finally {
            lock.unlock();
        }
    }

    private static Duration min(Duration a, Duration b) {
        return a.compareTo(b) <= 0 ? a : b;
    }
}
