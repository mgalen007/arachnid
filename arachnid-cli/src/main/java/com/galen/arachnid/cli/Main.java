package com.galen.arachnid.cli;

import com.galen.arachnid.fetch.FetchResult;
import com.galen.arachnid.fetch.Fetcher;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Main {
    private static final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public static void main(String[] args) {
        System.out.println("--- Arachnid Web Crawler ---");

        Fetcher fetcher = new Fetcher(client, Duration.ofSeconds(10), userAgent());

        String baseUrl = "https://jsonplaceholder.typicode.com";
        List<URI> urls = List.of(
                URI.create(baseUrl + "/"),
                URI.create(baseUrl + "/albums"),
                URI.create(baseUrl + "/posts"),
                URI.create(baseUrl + "/comments"));

        try (ExecutorService threadPool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<FetchResult>> futures = urls.stream()
                    .map(url -> CompletableFuture.supplyAsync(() -> fetcher.fetch(url), threadPool))
                    .toList();

            futures.forEach(future -> System.out.println(future.join()));
        }
    }

    /** Set ARACHNID_CONTACT (a URL or address) so site owners can reach whoever runs the crawler. */
    private static String userAgent() {
        String contact = System.getenv("ARACHNID_CONTACT");
        return contact == null || contact.isBlank() ? "Arachnid/0.1" : "Arachnid/0.1 (+" + contact + ")";
    }
}
