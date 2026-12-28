package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.SqliteFrontier;
import com.galen.arachnid.frontier.UrlNormalizer;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "crawl",
        description = "Start a new crawl.",
        mixinStandardHelpOptions = true,
        sortOptions = false,
        showDefaultValues = true)
final class CrawlCommand implements Callable<Integer> {
    @Parameters(paramLabel = "URL", description = "Where to start. Only this site is crawled.")
    private String url;

    @Option(
            names = {"-f", "--file"},
            paramLabel = "FILE",
            description = "Where to keep the crawl. Default: HOST.db")
    private Path file;

    @Option(
            names = "--max-depth",
            paramLabel = "N",
            defaultValue = "10",
            description = "Most links to follow in a row.")
    private int maxDepth;

    @Option(names = "--max-pages", paramLabel = "N", defaultValue = "10000", description = "Most URLs to visit.")
    private int maxPages;

    @Mixin
    private RunOptions options;

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() throws InterruptedException {
        URI seed = seed(url);
        Path target = file != null ? file : Path.of(seed.getHost() + ".db");
        if (Files.exists(target)) {
            throw new IllegalArgumentException(target + " already exists. Continue it with: arachnid resume " + target
                    + ", or choose another file with --file");
        }
        options.validate();
        FrontierConfig config = new FrontierConfig(seed, maxDepth, maxPages);
        return new CrawlRun(target, options, spec.commandLine()).run(SqliteFrontier.create(target, config));
    }

    /** People often leave out the "https://". */
    static URI seed(String text) {
        String url = text.contains("://") ? text : "https://" + text;
        try {
            return UrlNormalizer.normalize(new URI(url))
                    .orElseThrow(() -> new IllegalArgumentException("Not a web address: " + text));
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Not a web address: " + text, e);
        }
    }
}
