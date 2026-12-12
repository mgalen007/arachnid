import fetcher.Fetcher;
import fetcher.Result;
import links.LinkTask;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

public class Main {
    private static final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public static void main(String[] args) {
        System.out.println("--- Arachnid Web Crawler ---");

        ExecutorService threadPool = Executors.newVirtualThreadPerTaskExecutor();

        String baseUrl = "https://jsonplaceholder.typicode.com";
        List<LinkTask> tasks = List.of(
          new LinkTask(URI.create(baseUrl + "/")),
          new LinkTask(URI.create(baseUrl + "/albums")),
          new LinkTask(URI.create(baseUrl + "/posts")),
          new LinkTask(URI.create(baseUrl + "/comments"))
        );

        List<CompletableFuture<Result>> futures = new ArrayList<>();

        try {
            for (LinkTask task : tasks) {
                CompletableFuture<Result> future = CompletableFuture.supplyAsync(
                        new Fetcher(task, client),
                        threadPool
                );
                futures.add(future);
            }

            for (CompletableFuture<Result> future : futures) {
                System.out.println(future.join().toString());
            }
        } finally {
            threadPool.shutdown();
        }
    }
}
