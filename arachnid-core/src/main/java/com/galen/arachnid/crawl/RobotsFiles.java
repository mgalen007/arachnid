package com.galen.arachnid.crawl;

import com.galen.arachnid.fetch.FetchFailure;
import com.galen.arachnid.fetch.FetchResult;
import com.galen.arachnid.fetch.FetchSuccess;
import com.galen.arachnid.fetch.Fetcher;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads robots.txt once per scheme, host and port. Following RFC 9309, a missing file allows everything, while a server
 * error means nothing may be crawled.
 */
final class RobotsFiles {
    /** The name to look for in robots.txt, which is also the start of the user agent. */
    static final String ROBOT = "Arachnid";

    private static final int MAX_BYTES = 500 * 1024;
    private static final int MAX_REDIRECTS = 5;

    /** @param problem why the file could not be loaded, or null if it could */
    record Entry(RobotsRules rules, String problem) {}

    /** Lets one thread load a file while others that need the same file wait. */
    private static final class Slot {
        Entry entry;
    }

    private final Fetcher fetcher;
    private final CrawlOptions options;
    private final Map<String, Slot> slots = new ConcurrentHashMap<>();

    RobotsFiles(Fetcher fetcher, CrawlOptions options) {
        this.fetcher = fetcher;
        this.options = options;
    }

    Entry get(URI url) throws InterruptedException {
        Slot slot = slots.computeIfAbsent(url.getScheme() + "://" + url.getRawAuthority(), origin -> new Slot());
        synchronized (slot) {
            if (slot.entry == null) {
                slot.entry = load(url.resolve("/robots.txt"));
            }
            return slot.entry;
        }
    }

    private Entry load(URI url) throws InterruptedException {
        Duration delay = options.retryDelay();
        for (int attempt = 1; ; attempt++) {
            String problem;
            switch (follow(url)) {
                case FetchSuccess file
                when Crawler.TEMPORARY.contains(file.statusCode()) || file.statusCode() >= 500 ->
                    problem = "HTTP " + file.statusCode();
                case FetchSuccess file
                when file.statusCode() >= 200 && file.statusCode() <= 299 -> {
                    String text = new String(file.body(), StandardCharsets.UTF_8);
                    return new Entry(RobotsRules.parse(text, ROBOT), null);
                }
                case FetchSuccess file -> {
                    return new Entry(RobotsRules.ALLOW_ALL, null);
                }
                case FetchFailure failure -> {
                    if (failure.kind() == FetchFailure.Kind.INTERRUPTED) {
                        throw new InterruptedException();
                    }
                    problem = failure.message();
                }
            }
            if (attempt >= options.maxAttempts()) {
                // The rules are not used for pages of this origin, as the problem is reported first.
                return new Entry(RobotsRules.ALLOW_ALL, "Cannot load robots.txt: " + problem);
            }
            Thread.sleep(delay);
            delay = delay.multipliedBy(2).compareTo(options.maxRetryDelay()) < 0
                    ? delay.multipliedBy(2)
                    : options.maxRetryDelay();
        }
    }

    private FetchResult follow(URI url) {
        FetchResult result = fetcher.fetchFile(url, MAX_BYTES);
        for (int i = 0; i < MAX_REDIRECTS; i++) {
            if (!(result instanceof FetchSuccess response)
                    || !Crawler.REDIRECTS.contains(response.statusCode())
                    || response.location() == null) {
                break;
            }
            result = fetcher.fetchFile(response.location(), MAX_BYTES);
        }
        return result;
    }
}
