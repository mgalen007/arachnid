package com.galen.arachnid.crawl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.galen.arachnid.fetch.Fetcher;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.FrontierStats;
import com.galen.arachnid.frontier.SqliteFrontier;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

@Timeout(30)
class CrawlerTest {
    private static final CrawlOptions FAST = options(Duration.ZERO);

    @TempDir
    Path directory;

    private final Map<String, Handler> pages = new ConcurrentHashMap<>();
    private final Map<String, Integer> hits = new ConcurrentHashMap<>();
    private final ExecutorService serverThreads = Executors.newVirtualThreadPerTaskExecutor();
    private final HttpClient client = HttpClient.newHttpClient();
    private final List<Long> starts = Collections.synchronizedList(new ArrayList<>());
    private HttpServer server;
    private URI base;

    private interface Handler {
        void handle(HttpExchange exchange, int hit) throws IOException;
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            int hit = hits.merge(path, 1, Integer::sum);
            starts.add(System.nanoTime());
            pages.getOrDefault(path, (e, n) -> respond(e, 404, "")).handle(exchange, hit);
        });
        server.start();
        base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
    }

    @AfterEach
    void stopServer() {
        client.shutdownNow();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    @Test
    void crawlsEveryLinkedPageOnce() throws Exception {
        html("/", "<a href=/a>a</a> <a href=/b>b</a> <a href=http://elsewhere.invalid/>x</a>");
        html("/a", "<a href=/b>b</a> <a href=/>home</a>");
        html("/b", "<a href=/missing>m</a>");

        assertEquals(new FrontierStats(0, 0, 4, 0), crawl(10, FAST));
        assertEquals(Map.of("/robots.txt", 1, "/sitemap.xml", 1, "/", 1, "/a", 1, "/b", 1, "/missing", 1), hits);
    }

    @Test
    void stopsAtTheDepthLimit() throws Exception {
        html("/", "<a href=/1>1</a>");
        html("/1", "<a href=/2>2</a>");

        assertEquals(new FrontierStats(0, 0, 2, 0), crawl(1, FAST));
    }

    @Test
    void obeysNofollow() throws Exception {
        html("/", "<meta name=robots content=nofollow><a href=/a>a</a>");

        assertEquals(new FrontierStats(0, 0, 1, 0), crawl(10, FAST));
    }

    @Test
    void followsRedirectsAndResolvesLinksAgainstTheTarget() throws Exception {
        redirect("/", "/docs/index");
        html("/docs/index", "<a href=page>p</a>");
        html("/docs/page", "");

        assertEquals(new FrontierStats(0, 0, 3, 0), crawl(1, FAST));
        assertEquals(1, hits.get("/docs/page"));
    }

    @Test
    void survivesRedirectLoopsAndLeavesOtherSitesAlone() throws Exception {
        html("/", "<a href=/x>x</a> <a href=/out>o</a>");
        redirect("/x", "/y");
        redirect("/y", "/x");
        redirect("/out", "http://elsewhere.invalid/");

        assertEquals(new FrontierStats(0, 0, 4, 0), crawl(10, FAST));
    }

    @Test
    void onlyParsesHtml() throws Exception {
        pages.put("/", (exchange, hit) -> {
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            respond(exchange, 200, "<a href=/a>a</a>");
        });

        assertEquals(new FrontierStats(0, 0, 1, 0), crawl(10, FAST));
    }

    @Test
    void retriesTemporaryErrorsThenGivesUp() throws Exception {
        html("/", "<a href=/flaky>f</a> <a href=/broken>b</a>");
        pages.put("/flaky", (exchange, hit) -> respond(exchange, hit < 3 ? 503 : 200, ""));
        pages.put("/broken", (exchange, hit) -> respond(exchange, 500, ""));

        assertEquals(new FrontierStats(0, 0, 2, 1), crawl(10, FAST));
        assertEquals(3, hits.get("/flaky"));
        assertEquals(3, hits.get("/broken"));
    }

    @Test
    void waitsAsLongAsTheServerAsksUpToTheLimit() throws Exception {
        pages.put("/", (exchange, hit) -> {
            exchange.getResponseHeaders().add("Retry-After", "3600");
            respond(exchange, hit == 1 ? 429 : 200, "");
        });

        long start = System.nanoTime();
        assertEquals(new FrontierStats(0, 0, 1, 0), crawl(10, FAST));

        long millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        assertTrue(millis >= 300, "Waited only " + millis + " ms");
    }

    @Test
    void neverExceedsTheConcurrencyLimit() throws Exception {
        AtomicInteger current = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        StringBuilder links = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            links.append("<a href=/p").append(i).append(">p</a>");
            pages.put("/p" + i, (exchange, hit) -> {
                peak.accumulateAndGet(current.incrementAndGet(), Math::max);
                sleep(10);
                current.decrementAndGet();
                respond(exchange, 200, "");
            });
        }
        html("/", links.toString());

        assertEquals(new FrontierStats(0, 0, 41, 0), crawl(10, FAST));
        assertEquals(FAST.concurrency(), peak.get());
    }

    @Test
    void finishesOpenPagesWhenStoppedAndCanBeResumed() throws Exception {
        CountDownLatch reached = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        html("/", "<a href=/slow>s</a>");
        pages.put("/slow", (exchange, hit) -> {
            reached.countDown();
            await(release);
            respond(exchange, 200, "<a href=/last>l</a>");
        });
        html("/last", "");

        Path file = directory.resolve("crawl.db");
        try (Frontier frontier = SqliteFrontier.create(file, new FrontierConfig(base, 10, 100))) {
            Crawler crawler = crawler(frontier, FAST);
            Thread stopper = Thread.startVirtualThread(() -> {
                await(reached);
                crawler.stop();
                release.countDown();
            });
            crawler.run();
            stopper.join();
            assertEquals(new FrontierStats(1, 0, 2, 0), frontier.stats());
        }
        try (Frontier frontier = SqliteFrontier.open(file)) {
            crawler(frontier, FAST).run();
            assertEquals(new FrontierStats(0, 0, 3, 0), frontier.stats());
        }
        assertEquals(1, hits.get("/slow"));
    }

    @Test
    void obeysRobotsTxtAndSavesThePageLimitForAllowedPages() throws Exception {
        html("/robots.txt", "User-agent: *\nDisallow: /private");
        html("/", "<a href=/private/1>1</a> <a href=/private/2>2</a> <a href=/open>o</a> <a href=/moved>m</a>");
        html("/open", "");
        redirect("/moved", "/%70rivate/3");

        assertEquals(new FrontierStats(0, 0, 3, 0), crawl(10, FAST));
        assertEquals(Set.of("/robots.txt", "/sitemap.xml", "/", "/open", "/moved"), hits.keySet());
    }

    @Test
    void failsTheSeedIfRobotsTxtBlocksIt() throws Exception {
        html("/robots.txt", "User-agent: arachnid\nDisallow: /");

        assertEquals(new FrontierStats(0, 0, 0, 1), crawl(10, FAST));
        assertNull(hits.get("/"));
    }

    @Test
    void crawlsNothingWhileRobotsTxtIsBroken() throws Exception {
        pages.put("/robots.txt", (exchange, hit) -> respond(exchange, 503, ""));

        assertEquals(new FrontierStats(0, 0, 0, 1), crawl(10, FAST));
        assertEquals(Map.of("/robots.txt", 3), hits);
    }

    @Test
    void followsRobotsTxtRedirects() throws Exception {
        redirect("/robots.txt", "/robots-real.txt");
        html("/robots-real.txt", "User-agent: *\nDisallow: /");

        assertEquals(new FrontierStats(0, 0, 0, 1), crawl(10, FAST));
    }

    @Test
    void queuesPagesFromNestedSitemapsOnce() throws Exception {
        html("/robots.txt", "User-agent: *\nDisallow: /secret\nSitemap: " + base + "index.xml");
        html("/index.xml", "<sitemapindex><sitemap><loc>" + base + "pages.xml</loc></sitemap></sitemapindex>");
        html("/pages.xml", "<urlset>" + entry("orphan") + entry("secret") + "</urlset>");
        html("/", "");
        html("/orphan", "");

        assertEquals(new FrontierStats(0, 0, 2, 0), crawl(10, FAST));
        assertEquals(1, hits.get("/orphan"));

        try (Frontier frontier = SqliteFrontier.open(directory.resolve("crawl.db"))) {
            crawler(frontier, FAST).run();
        }
        assertEquals(1, hits.get("/pages.xml"));
    }

    @Test
    void spacesOutRequests() throws Exception {
        html("/", "<a href=/a>a</a> <a href=/b>b</a> <a href=/c>c</a>");
        Duration delay = Duration.ofMillis(60);

        crawl(10, options(delay));

        // The first two are robots.txt and the sitemap. The server may see a request a little late, so compare the
        // whole span instead of each gap.
        long millis = TimeUnit.NANOSECONDS.toMillis(starts.getLast() - starts.get(2));
        assertTrue(millis >= 3 * delay.toMillis() - 30, "4 pages were requested within " + millis + " ms");
    }

    @Test
    void obeysCrawlDelay() throws Exception {
        html("/robots.txt", "User-agent: *\nCrawl-delay: 0.1");
        html("/", "<a href=/a>a</a> <a href=/b>b</a> <a href=/c>c</a>");

        crawl(10, FAST);

        long millis = TimeUnit.NANOSECONDS.toMillis(starts.getLast() - starts.get(2));
        assertTrue(millis >= 270, "4 pages were requested within " + millis + " ms");
    }

    @Test
    void reportsWhenResultsCannotBeSaved() {
        pages.put("/", (exchange, hit) -> respond(exchange, 200, ""));
        try (Frontier frontier = SqliteFrontier.create(directory.resolve("crawl.db"), new FrontierConfig(base, 1, 1))) {
            Crawler crawler = crawler(new BrokenFrontier(frontier), FAST);

            assertThrows(IllegalStateException.class, crawler::run);
        }
    }

    private static CrawlOptions options(Duration delay) {
        return new CrawlOptions(4, delay, true, 3, Duration.ofMillis(1), Duration.ofMillis(300));
    }

    private String entry(String path) {
        return "<url><loc>" + base + path + "</loc></url>";
    }

    private FrontierStats crawl(int maxDepth, CrawlOptions options) throws InterruptedException {
        try (Frontier frontier =
                SqliteFrontier.create(directory.resolve("crawl.db"), new FrontierConfig(base, maxDepth, 100))) {
            crawler(frontier, options).run();
            return frontier.stats();
        }
    }

    private Crawler crawler(Frontier frontier, CrawlOptions options) {
        return new Crawler(frontier, new Fetcher(client, Duration.ofSeconds(5), "ArachnidTest", 100_000), options);
    }

    private void html(String path, String body) {
        pages.put(path, (exchange, hit) -> respond(exchange, 200, body));
    }

    private void redirect(String path, String target) {
        pages.put(path, (exchange, hit) -> {
            exchange.getResponseHeaders().add("Location", target);
            respond(exchange, 302, "");
        });
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    private static void sleep(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
