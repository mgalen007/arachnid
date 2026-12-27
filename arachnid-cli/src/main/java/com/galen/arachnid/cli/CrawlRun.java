package com.galen.arachnid.cli;

import com.galen.arachnid.crawl.Crawler;
import com.galen.arachnid.frontier.CrawlReader;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierStats;
import java.io.PrintWriter;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Runs a crawl, reports its progress and stops it cleanly on Ctrl-C. */
final class CrawlRun {
    private static final Duration PROGRESS_INTERVAL = Duration.ofSeconds(5);

    private final Path file;
    private final RunOptions options;
    private final PrintWriter err;

    CrawlRun(Path file, RunOptions options, PrintWriter err) {
        this.file = file;
        this.options = options;
        this.err = err;
    }

    /** Closes the frontier when done. Returns the exit code. */
    int run(Frontier frontier) throws InterruptedException {
        CountDownLatch saved = new CountDownLatch(1);
        try {
            try (frontier;
                    HttpClient client = HttpClient.newBuilder()
                            .followRedirects(HttpClient.Redirect.NEVER)
                            .connectTimeout(options.timeout())
                            .build()) {
                Crawler crawler = new Crawler(frontier, options.fetcher(client), options.crawlOptions());
                Runtime.getRuntime().addShutdownHook(new Thread(() -> stop(crawler, saved)));
                err.println("Crawling " + frontier.config().seed() + " into " + file + ". Press Ctrl-C to stop.");
                Thread progress = Thread.ofVirtual().start(() -> reportProgress(frontier));
                try {
                    crawler.run();
                } finally {
                    progress.interrupt();
                    progress.join();
                }
            }
            report();
            return 0;
        } finally {
            saved.countDown();
        }
    }

    /** Runs while the process is shutting down. Does nothing if the crawl is already over. */
    private void stop(Crawler crawler, CountDownLatch saved) {
        crawler.stop();
        try {
            // The open pages may take until the timeout to finish. If they take longer, a resume fetches them again.
            saved.await(options.timeout().toSeconds() + 5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void reportProgress(Frontier frontier) {
        try {
            while (true) {
                Thread.sleep(PROGRESS_INTERVAL);
                FrontierStats stats = frontier.stats();
                err.printf(
                        "%d done, %d failed, %d waiting%n",
                        stats.done(), stats.failed(), stats.pending() + stats.inProgress());
                err.flush();
            }
        } catch (InterruptedException e) {
            // The crawl is over.
        }
    }

    private void report() {
        try (CrawlReader reader = CrawlReader.open(file)) {
            StatusCommand.print(reader, err);
            if (reader.stats().isFinished()) {
                err.println("Get the results with: arachnid export " + file);
            } else {
                err.println("Continue with: arachnid resume " + file);
            }
        }
        err.flush();
    }
}
