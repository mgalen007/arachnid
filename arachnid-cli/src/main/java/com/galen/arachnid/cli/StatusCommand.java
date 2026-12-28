package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.CrawlReader;
import com.galen.arachnid.frontier.CrawlScope;
import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.FrontierStats;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(name = "status", description = "Show how far a crawl is, even while it runs.", mixinStandardHelpOptions = true)
final class StatusCommand implements Callable<Integer> {
    @Parameters(paramLabel = "FILE", description = "The crawl to look at.")
    private Path file;

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() {
        try (CrawlReader reader = CrawlReader.open(file)) {
            print(reader, spec.commandLine().getOut());
        }
        return 0;
    }

    static void print(CrawlReader reader, PrintWriter out) {
        FrontierConfig config = reader.config();
        FrontierStats stats = reader.stats();
        out.println((stats.isFinished() ? "Finished: " : "Not finished: ") + config.seed());
        out.printf("  done     %d%n", stats.done());
        out.printf("  failed   %d%n", stats.failed());
        reader.failures().forEach((reason, count) -> out.printf("    %d x %s%n", count, reason));
        out.printf("  waiting  %d%n", stats.pending() + stats.inProgress());
        if (stats.total() >= config.maxPages()) {
            out.printf("The limit of %d pages was reached, so some links may have been left out.%n", config.maxPages());
        }
        if (stats.total() == 1 && stats.done() == 1) {
            explainSinglePage(reader, config, out);
        }
        out.flush();
    }

    /** A site that moved to another domain otherwise looks like a site with one page. */
    private static void explainSinglePage(CrawlReader reader, FrontierConfig config, PrintWriter out) {
        try {
            reader.forEachPage(crawled -> {
                URI redirect = crawled.page().redirect();
                if (redirect != null && !CrawlScope.of(config.seed()).allows(redirect)) {
                    out.println("The site redirects to " + redirect + ". Crawl that address instead.");
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
