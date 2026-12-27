package com.galen.arachnid.cli;

import com.galen.arachnid.export.JsonLines;
import com.galen.arachnid.frontier.CrawlReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

@Command(
        name = "export",
        description = "Write the pages crawled so far as JSON, one per line.",
        mixinStandardHelpOptions = true)
final class ExportCommand implements Callable<Integer> {
    @Parameters(paramLabel = "FILE", description = "The crawl to export.")
    private Path file;

    @Option(
            names = {"-o", "--output"},
            paramLabel = "FILE",
            description = "Where to write. An existing file is replaced. Default: standard output")
    private Path output;

    @Override
    public Integer call() throws IOException {
        try (CrawlReader reader = CrawlReader.open(file)) {
            if (output != null) {
                if (Files.exists(output) && Files.isSameFile(output, file)) {
                    throw new IllegalArgumentException("The output would replace the crawl itself");
                }
                try (Writer out = Files.newBufferedWriter(output)) {
                    reader.forEachPage(page -> JsonLines.write(page, out));
                }
                return 0;
            }
            // JSON is always UTF-8, whatever the terminal uses.
            PrintWriter out = new PrintWriter(System.out, false, StandardCharsets.UTF_8);
            reader.forEachPage(page -> JsonLines.write(page, out));
            out.flush();
            return 0;
        }
    }
}
