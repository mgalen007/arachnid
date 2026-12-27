package com.galen.arachnid.cli;

import com.galen.arachnid.crawl.CrawlOptions;
import com.galen.arachnid.fetch.Fetcher;
import java.net.http.HttpClient;
import java.time.Duration;
import picocli.CommandLine.Help.Visibility;
import picocli.CommandLine.Option;

/** The options that crawl and resume share. */
final class RunOptions {
    @Option(names = "--concurrency", paramLabel = "N", defaultValue = "8", description = "Most pages to fetch at once.")
    private int concurrency;

    @Option(
            names = "--delay",
            paramLabel = "MS",
            defaultValue = "100",
            description = "Least time between requests, in milliseconds. A longer Crawl-delay in robots.txt wins."
                    + " Use 0 only for your own sites.")
    private int delay;

    @Option(
            names = "--timeout",
            paramLabel = "S",
            defaultValue = "10",
            description = "Most seconds to spend on one page.")
    private int timeout;

    @Option(
            names = "--attempts",
            paramLabel = "N",
            defaultValue = "4",
            description = "How often to try a page that has temporary errors.")
    private int attempts;

    @Option(
            names = "--max-page-kb",
            paramLabel = "KB",
            defaultValue = "5120",
            description = "Where to cut off long pages.")
    private int maxPageKb;

    @Option(names = "--no-sitemaps", description = "Only find pages by following links.")
    private boolean noSitemaps;

    @Option(
            names = "--contact",
            paramLabel = "TEXT",
            defaultValue = "${env:ARACHNID_CONTACT}",
            showDefaultValue = Visibility.NEVER,
            description = "A URL or address to send with each request, so site owners can reach you."
                    + " Default: the ARACHNID_CONTACT environment variable")
    private String contact;

    /** Called before a crawl file is created, so a wrong option does not leave one behind. */
    void validate() {
        crawlOptions();
        if (timeout < 1) {
            throw new IllegalArgumentException("--timeout must be 1 or more");
        }
        if (maxPageKb < 1 || maxPageKb > 1024 * 1024) {
            throw new IllegalArgumentException("--max-page-kb must be between 1 and 1048576");
        }
        if (contact != null && !contact.chars().allMatch(c -> c >= ' ' && c <= '~')) {
            throw new IllegalArgumentException("--contact may only contain plain ASCII characters");
        }
    }

    CrawlOptions crawlOptions() {
        CrawlOptions defaults = CrawlOptions.DEFAULT;
        return new CrawlOptions(
                concurrency,
                Duration.ofMillis(delay),
                !noSitemaps,
                attempts,
                defaults.retryDelay(),
                defaults.maxRetryDelay());
    }

    Fetcher fetcher(HttpClient client) {
        String userAgent = "Arachnid/" + Main.version();
        if (contact != null && !contact.isBlank()) {
            userAgent += " (+" + contact.strip() + ")";
        }
        return new Fetcher(client, timeout(), userAgent, maxPageKb * 1024);
    }

    Duration timeout() {
        return Duration.ofSeconds(timeout);
    }
}
