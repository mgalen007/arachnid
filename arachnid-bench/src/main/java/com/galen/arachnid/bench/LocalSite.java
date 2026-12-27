package com.galen.arachnid.bench;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A generated site for tests and benchmarks. Page 0 is the home page, and every page links to its ten children in a
 * tree, so all pages can be reached. It also links to ten other pages, so most links are repeats, as on real sites.
 */
public final class LocalSite implements AutoCloseable {
    private static final int CHILDREN = 10;
    /** About 16 KB of text, the size of a typical page without its scripts and styles. */
    private static final byte[] TEXT = ("<p class=\"text\">Lorem ipsum dolor sit <b>amet</b>, consectetur elit.</p>\n"
                            .repeat(220)
                    + "</body></html>")
            .getBytes(StandardCharsets.US_ASCII);

    static {
        // Otherwise the server waits 40 ms before some responses. It reads this once, when it is first used.
        System.setProperty("sun.net.httpserver.nodelay", "true");
    }

    private final int pages;
    private final HttpServer server;
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    /** @param port the port to listen on, or 0 for any free one */
    public LocalSite(int pages, int port) throws IOException {
        this.pages = pages;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 1024);
        server.setExecutor(threads);
        server.createContext("/", this::handle);
        server.start();
    }

    /** Serves a site until the process is killed, after printing its address. Takes the number of pages. */
    public static void main(String[] args) throws IOException {
        @SuppressWarnings("resource")
        LocalSite site = new LocalSite(Integer.parseInt(args[0]), 0);
        System.out.println(site.home());
    }

    public URI home() {
        return page(0);
    }

    public URI page(int number) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path(number));
    }

    private static String path(int number) {
        return number == 0 ? "/" : "/page/" + number;
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        int number = path.equals("/") ? 0 : path.matches("/page/[0-9]{1,8}") ? Integer.parseInt(path.substring(6)) : -1;
        if (number < 0 || number >= pages) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        StringBuilder html = new StringBuilder("<!doctype html><html><head><title>Page ")
                .append(number)
                .append("</title><meta name=\"description\" content=\"A generated page\"></head><body>");
        for (int i = 1; i <= CHILDREN; i++) {
            long child = (long) number * CHILDREN + i;
            if (child < pages) {
                link(html, (int) child);
            }
            link(html, (int) ((number * 31L + i * 7919L) % pages));
        }

        byte[] head = html.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(200, head.length + TEXT.length);
        exchange.getResponseBody().write(head);
        exchange.getResponseBody().write(TEXT);
        exchange.close();
    }

    private static void link(StringBuilder html, int number) {
        html.append("<a href=\"")
                .append(path(number))
                .append("\">Page ")
                .append(number)
                .append("</a>\n");
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }
}
