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
            print(reader, spec.commandLine().getOut(), Style.of(spec.commandLine()));
        }
        return 0;
    }

    static void print(CrawlReader reader, PrintWriter out, Style style) {
        FrontierConfig config = reader.config();
        FrontierStats stats = reader.stats();
        String state = stats.isFinished()
                ? style.green(style.check() + " Finished")
                : style.yellow(style.pause() + " Not finished");
        out.println(state + "  " + style.bold(config.seed().toString()));
        out.println();
        out.println("  " + style.bar(stats) + "  " + Style.number(Style.visited(stats)) + " of "
                + Style.number(stats.total()) + " pages");
        out.println();
        row(out, style.green("Done   "), stats.done());
        row(out, stats.failed() == 0 ? "Failed " : style.red("Failed "), stats.failed());
        reader.failures()
                .forEach((reason, count) ->
                        out.println(style.dim("    " + Style.number(count) + " " + style.times() + " " + reason)));
        row(out, "Waiting", stats.pending() + stats.inProgress());
        if (stats.total() >= config.maxPages()) {
            out.println();
            out.println(style.yellow("The limit of " + Style.number(config.maxPages())
                    + " pages was reached, so some links may have been left out."));
        }
        if (stats.total() == 1 && stats.done() == 1) {
            explainSinglePage(reader, config, out, style);
        }
        out.flush();
    }

    private static void row(PrintWriter out, String label, int count) {
        out.printf("  %s  %9s%n", label, Style.number(count));
    }

    /** A site that moved to another domain otherwise looks like a site with one page. */
    private static void explainSinglePage(CrawlReader reader, FrontierConfig config, PrintWriter out, Style style) {
        try {
            reader.forEachPage(crawled -> {
                URI redirect = crawled.page().redirect();
                if (redirect != null && !CrawlScope.of(config.seed()).allows(redirect)) {
                    out.println();
                    out.println(style.yellow("The site redirects to " + redirect + ". Crawl that address instead."));
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
