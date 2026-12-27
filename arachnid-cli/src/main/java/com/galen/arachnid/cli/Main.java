package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.FrontierException;
import picocli.CommandLine;
import picocli.CommandLine.Command;

@Command(
        name = "arachnid",
        description = "Crawls a website and lists its pages as JSON lines.",
        mixinStandardHelpOptions = true,
        versionProvider = Main.Version.class,
        subcommands = {CrawlCommand.class, ResumeCommand.class, StatusCommand.class, ExportCommand.class})
public final class Main {
    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    static CommandLine commandLine() {
        return new CommandLine(new Main()).setExecutionExceptionHandler((e, command, parsed) -> {
            // These messages are written for users. Anything else is a bug, so it keeps its stack trace.
            if (!(e instanceof FrontierException) && !(e instanceof IllegalArgumentException)) {
                throw e;
            }
            command.getErr().println("Error: " + e.getMessage());
            return 1;
        });
    }

    static String version() {
        String version = Main.class.getPackage().getImplementationVersion();
        return version == null ? "dev" : version;
    }

    static final class Version implements CommandLine.IVersionProvider {
        @Override
        public String[] getVersion() {
            return new String[] {"arachnid " + version()};
        }
    }
}
