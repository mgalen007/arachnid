package com.galen.arachnid.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.galen.arachnid.bench.LocalSite;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

@Timeout(60)
class MainTest {
    @TempDir
    Path directory;

    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    @Test
    void crawlsReportsAndExports() throws IOException {
        try (LocalSite site = new LocalSite(30, 0)) {
            assertEquals(0, run("crawl", site.home().toString(), "--file", crawl(), "--delay", "0"));
        }
        assertEquals(0, run("status", crawl()));
        assertTrue(out.toString().contains("Finished  http://127.0.0.1"), out.toString());
        assertTrue(out.toString().matches("(?s).*Done +30\\R.*"), out.toString());

        Path output = directory.resolve("pages.jsonl");
        assertEquals(0, run("export", crawl(), "-o", output.toString()));
        List<String> lines = Files.readAllLines(output);
        assertEquals(30, lines.size());
        assertTrue(lines.getFirst().contains("\"title\":\"Page 0\""), lines.getFirst());
    }

    @Test
    void retriesFailedPagesOnRequest() throws IOException {
        int port;
        try (LocalSite site = new LocalSite(1, 0)) {
            port = site.home().getPort();
        }
        String url = "http://127.0.0.1:" + port;
        assertEquals(0, run("crawl", url, "--file", crawl(), "--attempts", "1", "--delay", "0"));
        assertTrue(err.toString().matches("(?s).*Failed +1\\R.*"), err.toString());

        try (LocalSite site = new LocalSite(1, port)) {
            assertEquals(port, site.home().getPort());
            assertEquals(0, run("resume", crawl(), "--retry-failed", "--delay", "0"));
        }
        run("status", crawl());
        assertTrue(out.toString().matches("(?s).*Done +1\\R.*"), out.toString());
    }

    @Test
    void explainsMistakes() {
        assertEquals(1, run("resume", crawl()));
        assertEquals(1, run("status", crawl()));
        assertEquals(1, run("crawl", "ftp://example.com", "--file", crawl()));
        assertEquals(1, run("crawl", "example.com", "--file", crawl(), "--concurrency", "0"));
        assertEquals(2, run("crawl"));

        assertFalse(Files.exists(Path.of(crawl())), "A failed command left a crawl behind");
        assertFalse(err.toString().contains("\tat "), "Printed a stack trace");
    }

    @Test
    void usesNoColorsOutsideATerminal() throws IOException {
        try (LocalSite site = new LocalSite(3, 0)) {
            run("crawl", site.home().toString(), "--file", crawl(), "--delay", "0");
        }
        run("status", crawl());
        run();
        run("crwl");

        assertFalse((out.toString() + err).contains("\u001b"), "Printed color codes");
        assertTrue(out.toString().contains("Commands"), out.toString());
    }

    @Test
    void doesNotReplaceACrawl() throws IOException {
        Files.writeString(Path.of(crawl()), "precious");

        assertEquals(1, run("crawl", "example.com", "--file", crawl()));
        assertEquals("precious", Files.readString(Path.of(crawl())));
        assertTrue(err.toString().contains("arachnid resume"), err.toString());
    }

    @Test
    void acceptsAddressesWithoutAScheme() {
        assertEquals(URI.create("https://example.com/"), CrawlCommand.seed("example.com"));
        assertEquals(URI.create("https://localhost:8080/a"), CrawlCommand.seed("localhost:8080/a"));
        assertEquals(URI.create("http://example.com/"), CrawlCommand.seed("http://example.com"));
        assertThrows(IllegalArgumentException.class, () -> CrawlCommand.seed("not a url"));
    }

    private String crawl() {
        return directory.resolve("crawl.db").toString();
    }

    private int run(String... args) {
        CommandLine commandLine = Main.commandLine();
        commandLine.setOut(new PrintWriter(out, true));
        commandLine.setErr(new PrintWriter(err, true));
        return commandLine.execute(args);
    }
}
