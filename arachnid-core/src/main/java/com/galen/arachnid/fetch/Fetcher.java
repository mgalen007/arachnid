package com.galen.arachnid.fetch;

import com.galen.arachnid.fetch.FetchFailure.Kind;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Fetches single pages. Immutable, so one instance can be shared between threads. */
public final class Fetcher {
    /** Small unwanted bodies are read to the end, because cutting them off would close the connection. */
    private static final int MAX_UNWANTED_BYTES = 64 * 1024;

    private final HttpClient client;
    private final Duration timeout;
    private final String userAgent;
    private final int maxBodyBytes;

    /**
     * @param timeout the longest one fetch may take, including reading the body
     * @param maxBodyBytes where to cut off long pages
     */
    public Fetcher(HttpClient client, Duration timeout, String userAgent, int maxBodyBytes) {
        this.client = client;
        this.timeout = timeout;
        this.userAgent = userAgent;
        this.maxBodyBytes = maxBodyBytes;
    }

    /**
     * Fetches a page. The body is only kept for successful HTML responses.
     *
     * <p>Never throws for a bad URL or a failed request; those come back as a {@link FetchFailure}.
     */
    public FetchResult fetch(URI url) {
        return fetch(url, response -> {
            String contentType = response.headers().firstValue("Content-Type").orElse(null);
            boolean wanted = isSuccess(response.statusCode()) && ContentType.isHtml(contentType);
            return new BodyReader(wanted ? maxBodyBytes : MAX_UNWANTED_BYTES, wanted);
        });
    }

    /** Like {@link #fetch(URI)}, but keeps a successful body of any type, up to its own size limit. */
    public FetchResult fetchFile(URI url, int maxBytes) {
        return fetch(url, response -> {
            boolean wanted = isSuccess(response.statusCode());
            return new BodyReader(wanted ? maxBytes : MAX_UNWANTED_BYTES, wanted);
        });
    }

    private static boolean isSuccess(int status) {
        return status >= 200 && status <= 299;
    }

    private FetchResult fetch(URI url, HttpResponse.BodyHandler<BodyReader.Body> reader) {
        String scheme = url.getScheme();
        if (scheme == null) {
            return new FetchFailure(url, Kind.INVALID_URL, "URL has no scheme");
        }
        if (!scheme.equalsIgnoreCase("http") && !scheme.equalsIgnoreCase("https")) {
            return new FetchFailure(url, Kind.UNSUPPORTED_SCHEME, "Unsupported scheme: " + scheme);
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(url)
                    .header("User-Agent", userAgent)
                    .GET()
                    .build();
        } catch (IllegalArgumentException e) {
            return new FetchFailure(url, Kind.INVALID_URL, e.getMessage());
        }

        // HttpRequest.timeout() stops counting once the headers arrive, so the deadline is applied here.
        CompletableFuture<HttpResponse<BodyReader.Body>> pending = client.sendAsync(request, reader);
        try {
            HttpResponse<BodyReader.Body> response = pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);

            URI location = response.headers()
                    .firstValue("Location")
                    .map(value -> resolve(url, value))
                    .orElse(null);

            String contentType = response.headers().firstValue("Content-Type").orElse(null);
            Duration retryAfter = response.headers()
                    .firstValue("Retry-After")
                    .map(value -> retryAfter(value, Instant.now()))
                    .orElse(null);

            return new FetchSuccess(
                    url,
                    response.statusCode(),
                    contentType,
                    retryAfter,
                    response.body().bytes(),
                    response.body().truncated(),
                    location);

        } catch (InterruptedException e) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            return new FetchFailure(url, Kind.INTERRUPTED, "Interrupted");
        } catch (TimeoutException e) {
            pending.cancel(true);
            return new FetchFailure(url, Kind.RESPONSE_TIMEOUT, "Response timed out");
        } catch (ExecutionException e) {
            return failure(url, e.getCause());
        }
    }

    private static FetchFailure failure(URI url, Throwable cause) {
        return switch (cause) {
            case HttpConnectTimeoutException e -> new FetchFailure(url, Kind.CONNECT_TIMEOUT, "Connection timed out");
            case HttpTimeoutException e -> new FetchFailure(url, Kind.RESPONSE_TIMEOUT, "Response timed out");
            case IOException e -> new FetchFailure(url, Kind.IO, "Request failed: " + e);
            case Error e -> throw e;
            default -> new FetchFailure(url, Kind.IO, "Request failed: " + cause);
        };
    }

    /** Reads a Retry-After value, which is a number of seconds or a date. Returns null if it is neither. */
    static Duration retryAfter(String value, Instant now) {
        String text = value.strip();
        try {
            if (text.matches("[0-9]+")) {
                return Duration.ofSeconds(Integer.parseInt(text));
            }
            Instant date = ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant();
            return date.isAfter(now) ? Duration.between(now, date) : Duration.ZERO;
        } catch (NumberFormatException e) {
            return Duration.ofSeconds(Integer.MAX_VALUE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static URI resolve(URI base, String location) {
        try {
            return base.resolve(location);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
