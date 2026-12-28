package com.galen.arachnid.cli;

import com.galen.arachnid.crawl.Crawler;
import com.galen.arachnid.frontier.CrawlReader;
import com.galen.arachnid.frontier.Frontier;
import java.io.PrintWriter;
import java.net.http.HttpClient;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine;

/** Runs a crawl, reports its progress and stops it cleanly on Ctrl-C. */
final class CrawlRun {
    private final Path file;
    private final RunOptions options;
    private final PrintWriter err;
    private final Style style;

    CrawlRun(Path file, RunOptions options, CommandLine commandLine) {
        this.file = file;
        this.options = options;
        this.err = commandLine.getErr();
        this.style = Style.of(commandLine);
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
                err.println(style.bold("Crawling ")
                        + style.cyan(frontier.config().seed().toString())
                        + style.dim("  into " + file + ", Ctrl-C to stop"));
                try (Progress _ = new Progress(frontier, style, err)) {
                    crawler.run();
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

    private void report() {
        try (CrawlReader reader = CrawlReader.open(file)) {
            err.println();
            StatusCommand.print(reader, err, style);
            err.println();
            if (reader.stats().isFinished()) {
                err.println(style.dim("Get the results:  ") + "arachnid export " + file + " -o pages.jsonl");
            } else {
                err.println(style.dim("Continue:  ") + "arachnid resume " + file);
            }
        }
        err.flush();
    }
}
