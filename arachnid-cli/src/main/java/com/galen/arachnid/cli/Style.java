package com.galen.arachnid.cli;

import com.galen.arachnid.frontier.FrontierStats;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.Locale;
import picocli.CommandLine;

/**
 * Colors and symbols. Both are left out where they would not show properly, such as in a file or an old terminal.
 *
 * @param color whether to use colors and redraw lines
 * @param symbols whether to use characters outside ASCII
 */
record Style(boolean color, boolean symbols) {
    private static final int BAR_WIDTH = 24;
    private static final String SPINNER = "\u280b\u2819\u2839\u2838\u283c\u2834\u2826\u2827\u2807\u280f";
    private static final String PLAIN_SPINNER = "|/-\\";

    /** Picocli decides about colors: only in a terminal, and not if NO_COLOR is set. */
    static Style of(CommandLine commandLine) {
        String encoding = System.getProperty("stdout.encoding", "US-ASCII");
        boolean unicode = Charset.isSupported(encoding)
                && Charset.forName(encoding).newEncoder().canEncode('\u2588');
        return new Style(commandLine.getColorScheme().ansi().enabled(), unicode);
    }

    String bold(String text) {
        return paint("1", text);
    }

    String dim(String text) {
        return paint("2", text);
    }

    String red(String text) {
        return paint("31", text);
    }

    String green(String text) {
        return paint("32", text);
    }

    String yellow(String text) {
        return paint("33", text);
    }

    String cyan(String text) {
        return paint("36", text);
    }

    private String paint(String code, String text) {
        return color ? "\u001b[" + code + "m" + text + "\u001b[0m" : text;
    }

    String check() {
        return symbols ? "\u2714" : "*";
    }

    String pause() {
        return symbols ? "\u25cf" : "*";
    }

    String times() {
        return symbols ? "\u00d7" : "x";
    }

    String spinner(int frame) {
        String frames = symbols ? SPINNER : PLAIN_SPINNER;
        return String.valueOf(frames.charAt(frame % frames.length()));
    }

    /** How many of the pages found so far were visited. This can go down when a page has many new links. */
    String bar(FrontierStats stats) {
        int full = (int) ((long) BAR_WIDTH * visited(stats) / Math.max(1, stats.total()));
        return green((symbols ? "\u2588" : "#").repeat(full))
                + dim((symbols ? "\u2591" : ".").repeat(BAR_WIDTH - full));
    }

    static int visited(FrontierStats stats) {
        return stats.done() + stats.failed();
    }

    static String number(long number) {
        return String.format(Locale.ROOT, "%,d", number);
    }

    static String time(Duration time) {
        return time.toHours() > 0
                ? String.format("%d:%02d:%02d", time.toHours(), time.toMinutesPart(), time.toSecondsPart())
                : String.format("%d:%02d", time.toMinutes(), time.toSecondsPart());
    }
}
