package com.galen.arachnid.frontier;

import java.net.IDN;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rewrites equivalent spellings of a URL to one form, so each page is queued once. Follows the safe normalizations of
 * RFC 3986 section 6: it never reorders the query or changes trailing slashes, because servers may treat those as
 * different pages.
 */
public final class UrlNormalizer {
    private static final Pattern ESCAPE = Pattern.compile("%([0-9A-Fa-f]{2})");
    private static final Pattern HOST_AND_PORT = Pattern.compile("([^:\\[\\]]+)(?::([0-9]*))?");

    private UrlNormalizer() {}

    /** Returns the normalized URL, or empty if it is not an HTTP or HTTPS URL with a valid host. */
    public static Optional<URI> normalize(URI url) {
        if (url.getScheme() == null || url.getRawAuthority() == null) {
            return Optional.empty();
        }
        String scheme = url.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            return Optional.empty();
        }

        // User info is dropped, so credentials in links are neither sent nor stored.
        String host = url.getHost();
        int port = url.getPort();
        if (host == null) {
            // java.net.URI does not parse non-ASCII host names, so split the authority here.
            String authority = url.getRawAuthority();
            authority = authority.substring(authority.lastIndexOf('@') + 1);
            Matcher parts = HOST_AND_PORT.matcher(authority);
            if (!parts.matches()) {
                return Optional.empty();
            }
            try {
                host = IDN.toASCII(parts.group(1));
                String digits = parts.group(2);
                port = digits == null || digits.isEmpty() ? -1 : Integer.parseInt(digits);
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }

        StringBuilder result = new StringBuilder(scheme).append("://").append(host.toLowerCase(Locale.ROOT));

        int defaultPort = scheme.equals("http") ? 80 : 443;
        if (port != -1 && port != defaultPort) {
            result.append(':').append(port);
        }

        result.append(removeDotSegments(normalizeEscapes(url.getRawPath())));
        if (url.getRawQuery() != null) {
            result.append('?').append(normalizeEscapes(url.getRawQuery()));
        }

        try {
            URI normalized = URI.create(new URI(result.toString()).toASCIIString());
            // Still null for names that are not valid host names, such as those with underscores.
            return Optional.of(normalized).filter(candidate -> candidate.getHost() != null);
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    /** Decodes escapes that never needed encoding and upper-cases the rest. */
    private static String normalizeEscapes(String text) {
        return ESCAPE.matcher(text).replaceAll(match -> {
            char c = (char) Integer.parseInt(match.group(1), 16);
            boolean unreserved = c < 128 && (Character.isLetterOrDigit(c) || "-._~".indexOf(c) >= 0);
            return Matcher.quoteReplacement(
                    unreserved ? String.valueOf(c) : match.group().toUpperCase(Locale.ROOT));
        });
    }

    /** Unlike {@link URI#normalize()}, this keeps empty segments ({@code a//b}) and never leaves a leading "..". */
    private static String removeDotSegments(String path) {
        if (path.isEmpty()) {
            return "/";
        }
        String[] segments = path.substring(1).split("/", -1);
        Deque<String> kept = new ArrayDeque<>();
        for (int i = 0; i < segments.length; i++) {
            boolean dot = segments[i].equals(".");
            boolean dotDot = segments[i].equals("..");
            if (dotDot) {
                kept.pollLast();
            } else if (!dot) {
                kept.addLast(segments[i]);
            }
            // A trailing "." or ".." refers to a directory, so the slash stays.
            if ((dot || dotDot) && i == segments.length - 1) {
                kept.addLast("");
            }
        }
        return "/" + String.join("/", kept);
    }
}
