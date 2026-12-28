package com.galen.arachnid.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.galen.arachnid.bench.LocalSite;
import com.galen.arachnid.frontier.CrawlReader;
import com.galen.arachnid.frontier.FrontierException;
import com.galen.arachnid.frontier.FrontierStats;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** Runs the program as a process of its own and stops it halfway. */
@Timeout(120)
class ReleaseTest {
    private static final int PAGES = 10_000;

    @TempDir
    Path directory;

    @Test
    void exportsEveryPageOnceAfterBeingKilled() throws Exception {
        try (LocalSite site = new LocalSite(PAGES, 0)) {
            Process crawl = start("crawl", site.home().toString(), "--file", crawl().toString(), "--delay", "0");
            waitForPages(crawl, PAGES / 2);
            crawl.destroyForcibly().waitFor();

            FrontierStats killed = stats();
            assertTrue(killed.done() < PAGES, "The crawl finished before it was killed");

            assertEquals(0, start("resume", crawl().toString(), "--delay", "0").waitFor());
            assertEquals(new FrontierStats(0, 0, PAGES, 0), stats());

            Path output = directory.resolve("pages.jsonl");
            assertEquals(
                    0,
                    start("export", crawl().toString(), "-o", output.toString()).waitFor());
            List<String> exported = new ArrayList<>();
            for (String line : Files.readAllLines(output)) {
                exported.add(line.split("\"", 5)[3]);
            }
            List<String> expected = IntStream.range(0, PAGES)
                    .mapToObj(site::page)
                    .map(URI::toString)
                    .sorted()
                    .toList();
            assertEquals(expected, exported.stream().sorted().toList());
        }
    }

    /** Java cannot send Ctrl-C on Windows. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void finishesOpenPagesWhenAskedToStop() throws Exception {
        try (LocalSite site = new LocalSite(PAGES, 0)) {
            Process crawl = start("crawl", site.home().toString(), "--file", crawl().toString(), "--delay", "20");
            waitForPages(crawl, 10);
            crawl.destroy();

            assertTrue(crawl.waitFor(30, TimeUnit.SECONDS), "Did not stop");
            FrontierStats stopped = stats();
            assertEquals(0, stopped.inProgress());
            assertTrue(stopped.pending() > 0);
        }
    }

    private Path crawl() {
        return directory.resolve("crawl.db");
    }

    private Process start(String... args) throws IOException {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--enable-native-access=ALL-UNNAMED",
                "-cp",
                System.getProperty("java.class.path"),
                Main.class.getName()));
        command.addAll(List.of(args));
        return new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(directory.resolve("output.txt").toFile())
                .start();
    }

    private void waitForPages(Process process, int count) throws Exception {
        while (true) {
            try {
                if (stats().done() >= count) {
                    return;
                }
            } catch (FrontierException e) {
                // The crawl file is not ready yet.
            }
            assertTrue(process.isAlive(), () -> "The crawl ended early: " + output());
            Thread.sleep(20);
        }
    }

    private String output() {
        try {
            return Files.readString(directory.resolve("output.txt"));
        } catch (IOException e) {
            return e.toString();
        }
    }

    private FrontierStats stats() {
        try (CrawlReader reader = CrawlReader.open(crawl())) {
            return reader.stats();
        }
    }
}
