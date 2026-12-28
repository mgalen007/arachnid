package com.galen.arachnid.bench;

import com.galen.arachnid.crawl.CrawlOptions;
import com.galen.arachnid.crawl.Crawler;
import com.galen.arachnid.fetch.Fetcher;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.FrontierStats;
import com.galen.arachnid.frontier.SqliteFrontier;
import java.io.BufferedReader;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Measures a full crawl of a {@link LocalSite} that runs in a process of its own. Prints pages per second for a cold
 * run and several warm ones, and the peak memory of the whole process.
 *
 * <p>Run it with {@code ./mvnw -pl arachnid-bench -am package exec:exec -DskipTests}. System properties: {@code pages} (10000), {@code concurrency} (32) and {@code runs} (4).
 */
public final class Benchmark {
    private Benchmark() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        int pages = Integer.getInteger("pages", 10_000);
        int concurrency = Integer.getInteger("concurrency", 32);
        int runs = Integer.getInteger("runs", 4);

        Process site = new ProcessBuilder(
                        Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                        // Without this, the server waits 40 ms before some responses.
                        "-Dsun.net.httpserver.nodelay=true",
                        "-cp",
                        System.getProperty("java.class.path"),
                        LocalSite.class.getName(),
                        Integer.toString(pages))
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        try (BufferedReader output = site.inputReader()) {
            URI home = URI.create(output.readLine());
            System.out.printf("%d pages, %d at once%n", pages, concurrency);
            for (int run = 1; run <= runs; run++) {
                double seconds = crawl(home, pages, concurrency);
                System.out.printf("run %d: %.2f s, %.0f pages/s%n", run, seconds, pages / seconds);
            }
        } finally {
            site.destroy();
        }
        printPeakMemory();
    }

    private static double crawl(URI home, int pages, int concurrency) throws IOException, InterruptedException {
        Path directory = Files.createTempDirectory("arachnid-bench");
        Path file = directory.resolve("crawl.db");
        CrawlOptions options =
                new CrawlOptions(concurrency, Duration.ZERO, false, 1, Duration.ZERO, Duration.ofSeconds(1));
        long start = System.nanoTime();
        try (HttpClient client = HttpClient.newHttpClient();
                Frontier frontier = SqliteFrontier.create(file, new FrontierConfig(home, 1_000, pages))) {
            new Crawler(frontier, new Fetcher(client, Duration.ofSeconds(10), "Arachnid", 1024 * 1024), options).run();
            double seconds = (System.nanoTime() - start) / 1e9;
            FrontierStats expected = new FrontierStats(0, 0, pages, 0);
            if (!frontier.stats().equals(expected)) {
                throw new IllegalStateException("Expected " + expected + " but got " + frontier.stats());
            }
            return seconds;
        } finally {
            for (Path created : List.of(file, Path.of(file + ".lock"), directory)) {
                Files.deleteIfExists(created);
            }
        }
    }

    /** Linux only. Includes the heap, native memory and SQLite's cache. */
    private static void printPeakMemory() throws IOException {
        Path status = Path.of("/proc/self/status");
        if (Files.exists(status)) {
            for (String line : Files.readAllLines(status)) {
                if (line.startsWith("VmHWM:")) {
                    System.out.println("peak memory: " + Long.parseLong(line.replaceAll("[^0-9]", "")) / 1024 + " MB");
                }
            }
        }
    }
}
