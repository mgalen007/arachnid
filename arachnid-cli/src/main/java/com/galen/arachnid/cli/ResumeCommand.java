package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.SqliteFrontier;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

@Command(
        name = "resume",
        description = "Continue a crawl that was stopped, with the limits it was started with.",
        mixinStandardHelpOptions = true,
        showDefaultValues = true)
final class ResumeCommand implements Callable<Integer> {
    @Parameters(paramLabel = "FILE", description = "The crawl to continue.")
    private Path file;

    @Option(names = "--retry-failed", description = "Also try the failed pages again.")
    private boolean retryFailed;

    @Mixin
    private RunOptions options;

    @Spec
    private CommandSpec spec;

    @Override
    public Integer call() throws InterruptedException {
        options.validate();
        SqliteFrontier frontier = SqliteFrontier.open(file);
        if (retryFailed) {
            frontier.requeueFailed();
        }
        return new CrawlRun(file, options, spec.commandLine().getErr()).run(frontier);
    }
}
