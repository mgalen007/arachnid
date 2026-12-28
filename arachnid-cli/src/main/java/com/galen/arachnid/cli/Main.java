package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.FrontierException;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Spec;

@Command(
        name = "arachnid",
        header = {"", "  @|bold,magenta /\\/\\(oo)/\\/\\|@  @|bold arachnid|@", ""},
        description = "Crawls a website and lists its pages as JSON lines.",
        synopsisHeading = "@|bold Usage|@  ",
        optionListHeading = "%n@|bold Options|@%n",
        commandListHeading = "%n@|bold Commands|@%n",
        footerHeading = "%n@|bold Example|@%n",
        footer = {
            "  arachnid crawl https://example.com",
            "  arachnid export example.com.db -o pages.jsonl",
            "",
            "Run @|yellow arachnid <command> --help|@ to see the options of a command."
        },
        mixinStandardHelpOptions = true,
        versionProvider = Main.Version.class,
        subcommands = {CrawlCommand.class, ResumeCommand.class, StatusCommand.class, ExportCommand.class})
public final class Main implements Runnable {
    @Spec
    private CommandSpec spec;

    /** Without a command, show what there is. */
    @Override
    public void run() {
        spec.commandLine().usage(spec.commandLine().getOut());
    }

    public static void main(String[] args) {
        System.exit(commandLine().execute(args));
    }

    static CommandLine commandLine() {
        CommandLine main = new CommandLine(new Main());
        for (CommandLine command : main.getSubcommands().values()) {
            command.getCommandSpec()
                    .usageMessage()
                    .synopsisHeading("@|bold Usage|@  ")
                    .descriptionHeading("%n")
                    .parameterListHeading("%n")
                    .optionListHeading("%n@|bold Options|@%n");
        }
        // The default prints the whole help after each typing mistake, which hides the message.
        main.setParameterExceptionHandler((e, args) -> {
            CommandLine command = e.getCommandLine();
            printError(command, e.getMessage());
            command.getErr().println("See: " + command.getCommandSpec().qualifiedName() + " --help");
            return command.getCommandSpec().exitCodeOnInvalidInput();
        });
        return main.setExecutionExceptionHandler((e, command, parsed) -> {
            // These messages are written for users. Anything else is a bug, so it keeps its stack trace.
            if (!(e instanceof FrontierException) && !(e instanceof IllegalArgumentException)) {
                throw e;
            }
            printError(command, e.getMessage());
            return 1;
        });
    }

    private static void printError(CommandLine command, String message) {
        command.getErr().println(Style.of(command).red("Error: ") + message);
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
