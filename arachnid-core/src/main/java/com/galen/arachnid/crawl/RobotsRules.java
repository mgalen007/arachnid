package com.galen.arachnid.crawl;

import com.galen.arachnid.frontier.UrlNormalizer;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The part of a robots.txt file that applies to one crawler, following RFC 9309. The longest matching rule wins, and an
 * allow rule wins a tie.
 *
 * @param crawlDelay the Crawl-delay, which is not in the RFC but widely used, or zero if there is none
 */
record RobotsRules(List<Rule> rules, Duration crawlDelay, List<URI> sitemaps) {
    static final RobotsRules ALLOW_ALL = new RobotsRules(List.of(), Duration.ZERO, List.of());

    /** @param pattern a path prefix, where "*" matches anything and a final "$" matches the end */
    record Rule(boolean allow, String pattern) {}

    /** The rules for one named crawler or for "*". A crawler can be named in several places in the file. */
    private static final class Group {
        final List<Rule> rules = new ArrayList<>();
        boolean named;
        Duration crawlDelay = Duration.ZERO;
    }

    /** @param robot the name of the crawler, without a version */
    static RobotsRules parse(String text, String robot) {
        Group own = new Group();
        Group everyone = new Group();
        List<Group> current = new ArrayList<>();
        List<URI> sitemaps = new ArrayList<>();
        boolean readingNames = false;

        for (String line : text.replace("\uFEFF", "").split("\\R")) {
            String[] parts = line.split("#", 2)[0].split(":", 2);
            if (parts.length < 2) {
                continue;
            }
            String key = parts[0].strip().toLowerCase(Locale.ROOT);
            String value = parts[1].strip();

            switch (key) {
                case "user-agent" -> {
                    if (!readingNames) {
                        current.clear();
                        readingNames = true;
                    }
                    if (value.equals("*")) {
                        current.add(everyone);
                    } else if (value.split("[/\\s]", 2)[0].equalsIgnoreCase(robot)) {
                        own.named = true;
                        current.add(own);
                    }
                }
                case "allow", "disallow" -> {
                    readingNames = false;
                    // An empty "Disallow:" blocks nothing.
                    if (!value.isEmpty()) {
                        Rule rule = new Rule(key.equals("allow"), normalize(value));
                        current.forEach(group -> group.rules.add(rule));
                    }
                }
                case "crawl-delay" -> {
                    readingNames = false;
                    Duration delay = seconds(value);
                    current.forEach(group -> group.crawlDelay = delay);
                }
                case "sitemap" -> {
                    try {
                        UrlNormalizer.normalize(new URI(value)).ifPresent(sitemaps::add);
                    } catch (URISyntaxException e) {
                        // Skip it, like any other line that makes no sense.
                    }
                }
                default -> {}
            }
        }
        Group group = own.named ? own : everyone;
        return new RobotsRules(List.copyOf(group.rules), group.crawlDelay, List.copyOf(sitemaps));
    }

    /** @param url a normalized URL */
    boolean allows(URI url) {
        String path = url.getRawQuery() == null ? url.getRawPath() : url.getRawPath() + "?" + url.getRawQuery();
        Rule best = null;
        for (Rule rule : rules) {
            int longer = best == null
                    ? 1
                    : Integer.compare(rule.pattern().length(), best.pattern().length());
            if ((longer > 0 || (longer == 0 && rule.allow())) && matches(rule.pattern(), path)) {
                best = rule;
            }
        }
        return best == null || best.allow();
    }

    /** Takes no more than a pass over the path per "*", so a hostile pattern cannot slow the crawl down. */
    private static boolean matches(String pattern, String path) {
        boolean toEnd = pattern.endsWith("$");
        String[] parts = (toEnd ? pattern.substring(0, pattern.length() - 1) : pattern).split("\\*", -1);
        if (!path.startsWith(parts[0])) {
            return false;
        }
        int position = parts[0].length();
        for (int i = 1; i < parts.length; i++) {
            if (toEnd && i == parts.length - 1) {
                return path.length() - parts[i].length() >= position && path.endsWith(parts[i]);
            }
            int found = path.indexOf(parts[i], position);
            if (found < 0) {
                return false;
            }
            position = found + parts[i].length();
        }
        return !toEnd || position == path.length();
    }

    /** Encodes a pattern the same way as the URLs it is compared with. */
    private static String normalize(String pattern) {
        StringBuilder ascii = new StringBuilder();
        for (byte b : pattern.getBytes(StandardCharsets.UTF_8)) {
            if (b < 0) {
                ascii.append(String.format("%%%02X", b & 0xFF));
            } else {
                ascii.append((char) b);
            }
        }
        return UrlNormalizer.normalizeEscapes(ascii.toString());
    }

    private static Duration seconds(String value) {
        try {
            double seconds = Double.parseDouble(value);
            return seconds > 0 && seconds < 1e6 ? Duration.ofMillis((long) (seconds * 1000)) : Duration.ZERO;
        } catch (NumberFormatException e) {
            return Duration.ZERO;
        }
    }
}
