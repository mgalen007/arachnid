package com.galen.arachnid.cli;

import com.galen.arachnid.crawl.CrawlOptions;
import com.galen.arachnid.crawl.Crawler;
import com.galen.arachnid.fetch.Fetcher;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.SqliteFrontier;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/** A stand-in until the real commands exist: crawls a site into a file, or resumes it if the file exists. */
public class Main {
    public static void main(String[] args) throws InterruptedException {
        if (args.length != 2) {
            System.err.println("Usage: arachnid <url> <crawl file>");
            System.exit(2);
        }
        Path file = Path.of(args[1]);
        try (HttpClient client = HttpClient.newBuilder()
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .connectTimeout(Duration.ofSeconds(5))
                        .build();
                Frontier frontier = Files.exists(file)
                        ? SqliteFrontier.open(file)
                        : SqliteFrontier.create(file, new FrontierConfig(URI.create(args[0]), 3, 100))) {
            new Crawler(
                            frontier,
                            new Fetcher(client, Duration.ofSeconds(10), userAgent(), 5 * 1024 * 1024),
                            CrawlOptions.DEFAULT)
                    .run();
            System.out.println(frontier.stats());
        }
    }

    /** Set ARACHNID_CONTACT (a URL or address) so site owners can reach whoever runs the crawler. */
    private static String userAgent() {
        String contact = System.getenv("ARACHNID_CONTACT");
        return contact == null || contact.isBlank() ? "Arachnid/0.1" : "Arachnid/0.1 (+" + contact + ")";
    }
}
