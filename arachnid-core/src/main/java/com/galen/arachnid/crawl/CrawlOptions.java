package com.galen.arachnid.crawl;

import java.time.Duration;

/**
 * How a crawl behaves while it runs. Unlike the limits in the frontier, these can change when a crawl is resumed.
 *
 * @param concurrency the most pages to fetch at once
 * @param delay the least time between the starts of two requests. A longer Crawl-delay in robots.txt wins.
 * @param sitemaps whether to queue the pages listed in the site's sitemaps
 * @param maxAttempts how often to try a page before giving up, including the first time
 * @param retryDelay the wait before the first retry, which doubles with each further one
 * @param maxRetryDelay the longest wait before a retry, even if the server asks for more
 */
public record CrawlOptions(
        int concurrency,
        Duration delay,
        boolean sitemaps,
        int maxAttempts,
        Duration retryDelay,
        Duration maxRetryDelay) {
    public static final CrawlOptions DEFAULT =
            new CrawlOptions(8, Duration.ofMillis(100), true, 4, Duration.ofSeconds(1), Duration.ofMinutes(5));

    public CrawlOptions {
        if (concurrency < 1) {
            throw new IllegalArgumentException("concurrency must be 1 or more");
        }
        if (delay.isNegative()) {
            throw new IllegalArgumentException("delay must be 0 or more");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be 1 or more");
        }
        if (retryDelay.isNegative() || maxRetryDelay.compareTo(retryDelay) < 0) {
            throw new IllegalArgumentException("retryDelay must be between 0 and maxRetryDelay");
        }
    }
}
