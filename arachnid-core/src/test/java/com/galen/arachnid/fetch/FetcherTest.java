package com.galen.arachnid.fetch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.galen.arachnid.fetch.FetchFailure.Kind;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(10)
class FetcherTest {
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService serverThreads = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient client = HttpClient.newHttpClient();
    private final Fetcher fetcher = new Fetcher(client, Duration.ofSeconds(1), "ArachnidTest", 100_000);

    private HttpServer server;
    private URI base;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(serverThreads);
        server.start();
        base = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterEach
    void stopServer() {
        release.countDown();
        client.shutdownNow();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Test
    void returnsBodyAndStatus() {
        serve("/ok", respond(200, "hello", null));

        FetchSuccess result = success("/ok");

        assertEquals(200, result.statusCode());
        assertEquals("hello", new String(result.body(), StandardCharsets.UTF_8));
        assertNull(result.location());
    }

    @Test
    void errorStatusIsStillAResponse() {
        serve("/missing", respond(404, "no", null));

        assertEquals(404, success("/missing").statusCode());
    }

    @Test
    void resolvesRelativeRedirect() {
        serve("/old", respond(301, "", "/next"));

        assertEquals(base.resolve("/next"), success("/old").location());
    }

    @Test
    void ignoresMalformedRedirect() {
        serve("/bad", respond(302, "", "/a b"));

        FetchSuccess result = success("/bad");

        assertEquals(302, result.statusCode());
        assertNull(result.location());
    }

    @Test
    void cutsOffLongPages() {
        serve("/long", respond(200, "x".repeat(5_000_000), null));

        FetchSuccess result = success("/long");

        assertEquals(100_000, result.body().length);
        assertTrue(result.truncated());
    }

    @Test
    void keepsAPageThatExactlyFits() {
        serve("/fits", respond(200, "x".repeat(100_000), null));

        FetchSuccess result = success("/fits");

        assertEquals(100_000, result.body().length);
        assertFalse(result.truncated());
    }

    @Test
    void onlyKeepsOtherTypesWhenAskedTo() {
        serve("/image", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "image/png");
            respond(200, "x".repeat(5_000_000), null).handle(exchange);
        });

        assertEquals(0, success("/image").body().length);
        FetchSuccess file = assertInstanceOf(FetchSuccess.class, fetcher.fetchFile(base.resolve("/image"), 10));
        assertEquals(10, file.body().length);
    }

    @Test
    void readsContentTypes() {
        assertTrue(ContentType.isHtml(null));
        assertTrue(ContentType.isHtml("Text/HTML; charset=utf-8"));
        assertFalse(ContentType.isHtml("application/pdf"));
        assertEquals("utf-8", ContentType.charset("text/html; Charset=\"utf-8\""));
        assertNull(ContentType.charset("text/html; charset=nonsense"));
        assertNull(ContentType.charset("text/html"));
    }

    @Test
    void reportsContentTypeAndRetryAfter() {
        serve("/busy", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.getResponseHeaders().add("Retry-After", "7");
            respond(429, "", null).handle(exchange);
        });

        FetchSuccess result = success("/busy");

        assertEquals("text/html; charset=utf-8", result.contentType());
        assertEquals(Duration.ofSeconds(7), result.retryAfter());
    }

    @Test
    void readsBothFormsOfRetryAfter() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        assertEquals(Duration.ofSeconds(120), Fetcher.retryAfter(" 120 ", now));
        assertEquals(Duration.ofSeconds(30), Fetcher.retryAfter("Thu, 01 Jan 2026 00:00:30 GMT", now));
        assertEquals(Duration.ZERO, Fetcher.retryAfter("Wed, 31 Dec 2025 00:00:00 GMT", now));
        assertEquals(Duration.ofSeconds(Integer.MAX_VALUE), Fetcher.retryAfter("99999999999999", now));
        assertNull(Fetcher.retryAfter("soon", now));
        assertNull(Fetcher.retryAfter("-5", now));
    }

    @Test
    void reportsUnsupportedScheme() {
        assertFailure(Kind.UNSUPPORTED_SCHEME, URI.create("mailto:a@example.com"));
    }

    @Test
    void reportsUrlWithoutScheme() {
        assertFailure(Kind.INVALID_URL, URI.create("/relative"));
    }

    @Test
    void reportsUrlWithoutHost() {
        assertFailure(Kind.INVALID_URL, URI.create("http:nohost"));
    }

    @Test
    void reportsRefusedConnection() {
        server.stop(0);

        assertFailure(Kind.IO, base);
    }

    @Test
    void timesOutWhenHeadersNeverArrive() {
        serve("/silent", exchange -> await());

        assertFailure(Kind.RESPONSE_TIMEOUT, base.resolve("/silent"));
    }

    @Test
    void timesOutWhenBodyStalls() {
        serve("/stall", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            OutputStream body = exchange.getResponseBody();
            body.write("partial".getBytes(StandardCharsets.UTF_8));
            body.flush();
            await();
        });

        assertFailure(Kind.RESPONSE_TIMEOUT, base.resolve("/stall"));
    }

    private void serve(String path, HttpHandler handler) {
        server.createContext(path, handler);
    }

    private static HttpHandler respond(int status, String body, String location) {
        return exchange -> {
            if (location != null) {
                exchange.getResponseHeaders().add("Location", location);
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        };
    }

    private void await() {
        try {
            release.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private FetchSuccess success(String path) {
        return assertInstanceOf(FetchSuccess.class, fetcher.fetch(base.resolve(path)));
    }

    private void assertFailure(Kind kind, URI url) {
        FetchFailure failure = assertInstanceOf(FetchFailure.class, fetcher.fetch(url));
        assertEquals(kind, failure.kind());
    }
}
