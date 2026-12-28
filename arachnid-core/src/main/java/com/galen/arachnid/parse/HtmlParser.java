package com.galen.arachnid.parse;

import com.galen.arachnid.frontier.UrlNormalizer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/** Extracts metadata and links from HTML. */
public final class HtmlParser {
    private static final Pattern BARE_PERCENT = Pattern.compile("%(?![0-9A-Fa-f]{2})");
    private static final Pattern CANONICAL = Pattern.compile("(?i)\\bcanonical\\b");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private HtmlParser() {}

    /**
     * @param pageUrl the URL the HTML was served from, which relative links are resolved against. After a redirect,
     *     this is the redirect target.
     * @param charset the charset the server declared, or null to detect it from the HTML
     */
    public static ParsedPage parse(URI pageUrl, byte[] html, String charset) {
        Document document;
        try {
            document = Jsoup.parse(new ByteArrayInputStream(html), charset, pageUrl.toString());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }

        Set<URI> links = new LinkedHashSet<>();
        Set<String> robots = new LinkedHashSet<>();
        Element canonical = null;
        Element description = null;
        // One pass over the page is much faster than a CSS query for each kind of element.
        for (Element element : document.getAllElements()) {
            switch (element.normalName()) {
                case "a", "area" -> {
                    if (element.hasAttr("href")) {
                        resolve(element).ifPresent(links::add);
                    }
                }
                case "link" -> {
                    if (canonical == null
                            && element.hasAttr("href")
                            && CANONICAL.matcher(element.attr("rel")).find()) {
                        canonical = element;
                    }
                }
                case "meta" -> {
                    String name = element.attr("name").strip();
                    if (name.equalsIgnoreCase("robots")) {
                        for (String directive : element.attr("content").split(",")) {
                            robots.add(directive.strip().toLowerCase(Locale.ROOT));
                        }
                    } else if (description == null && name.equalsIgnoreCase("description")) {
                        description = element;
                    }
                }
                default -> {}
            }
        }

        return new ParsedPage(
                pageUrl,
                text(document.title()),
                description == null ? null : text(description.attr("content")),
                canonical == null ? null : resolve(canonical).orElse(null),
                robots.contains("noindex") || robots.contains("none"),
                robots.contains("nofollow") || robots.contains("none"),
                List.copyOf(links));
    }

    private static String text(String raw) {
        String collapsed = WHITESPACE.matcher(raw).replaceAll(" ").strip();
        return collapsed.isEmpty() ? null : collapsed;
    }

    private static Optional<URI> resolve(Element element) {
        String url = element.absUrl("href");
        // The fragment never reaches the server, and may hold characters that would fail to parse.
        int fragment = url.indexOf('#');
        if (fragment >= 0) {
            url = url.substring(0, fragment);
        }
        try {
            return UrlNormalizer.normalize(new URI(escape(url)));
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    /** Encodes characters that browsers accept in links but {@link URI} rejects. */
    private static String escape(String url) {
        String text = BARE_PERCENT.matcher(url).replaceAll("%25");
        // In a path, unlike a query, URI rejects square brackets.
        int authority = text.indexOf("//");
        int path = authority < 0 ? -1 : text.indexOf('/', authority + 2);
        int query = path < 0 ? -1 : text.indexOf('?', path);

        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            boolean illegal = "\"<>\\^`{|}".indexOf(c) >= 0
                    || Character.isISOControl(c)
                    || Character.isSpaceChar(c)
                    || (path >= 0 && i > path && (query < 0 || i < query) && (c == '[' || c == ']'));
            if (illegal) {
                for (byte b : String.valueOf(c).getBytes(StandardCharsets.UTF_8)) {
                    result.append('%').append(String.format("%02X", b & 0xFF));
                }
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }
}
