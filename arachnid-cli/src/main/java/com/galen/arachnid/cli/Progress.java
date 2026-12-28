package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierStats;
import java.io.PrintWriter;
import java.time.Duration;
import java.util.Locale;

/** Shows how a crawl is going until it is closed: one live line in a terminal, or a new line now and then elsewhere. */
final class Progress implements AutoCloseable {
    private static final Duration LIVE_INTERVAL = Duration.ofMillis(200);
    private static final Duration PLAIN_INTERVAL = Duration.ofSeconds(5);
    private static final String CLEAR_LINE = "\r\u001b[K";
    /** Keeps the line from continuing on the next one in a narrow terminal, where it could not be cleared. */
    private static final String WRAP_OFF = "\u001b[?7l";

    private static final String WRAP_ON = "\u001b[?7h";

    private final Frontier frontier;
    private final Style style;
    private final PrintWriter out;
    private final long start = System.nanoTime();
    private final int visitedBefore;
    private final Thread thread;

    Progress(Frontier frontier, Style style, PrintWriter out) {
        this.frontier = frontier;
        this.style = style;
        this.out = out;
        this.visitedBefore = Style.visited(frontier.stats());
        this.thread = Thread.ofVirtual().start(this::show);
    }

    private void show() {
        Duration interval = style.color() ? LIVE_INTERVAL : PLAIN_INTERVAL;
        try {
            for (int frame = 0; ; frame++) {
                Thread.sleep(interval);
                long before = System.nanoTime();
                FrontierStats stats = frontier.stats();
                Duration cost = Duration.ofNanos(System.nanoTime() - before);
                String line = line(stats, Duration.ofNanos(System.nanoTime() - start), frame);
                out.print(style.color() ? CLEAR_LINE + WRAP_OFF + line + WRAP_ON : line + System.lineSeparator());
                out.flush();
                // Counting a very large crawl holds up the crawl itself, so do it less often then.
                Thread.sleep(cost.multipliedBy(20));
            }
        } catch (InterruptedException e) {
            // The crawl is over.
        }
    }

    private String line(FrontierStats stats, Duration elapsed, int frame) {
        int visited = Style.visited(stats);
        double rate = (visited - visitedBefore) * 1000.0 / Math.max(1, elapsed.toMillis());
        String counts = Style.number(visited) + " of " + Style.number(stats.total()) + " pages";
        String details = String.format(Locale.ROOT, "%.1f/s  %s", rate, Style.time(elapsed));
        String failed = stats.failed() == 0 ? "" : "  " + style.red(Style.number(stats.failed()) + " failed");
        if (!style.color()) {
            return counts + "  " + details + failed;
        }
        return "  " + style.cyan(style.spinner(frame)) + " " + style.bar(stats) + "  " + style.bold(counts) + "  "
                + style.dim(details) + failed;
    }

    @Override
    public void close() {
        thread.interrupt();
        boolean interrupted = false;
        while (thread.isAlive()) {
            try {
                thread.join();
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        if (style.color()) {
            out.print(CLEAR_LINE);
            out.flush();
        }
    }
}
