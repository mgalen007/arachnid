import fetcher.Fetcher;
import fetcher.Result;
import links.LinkTask;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;

public class Main {
    private static final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public static void main(String[] args) {
        System.out.println("--- Arachnid Web Crawler ---");

        Fetcher f = new Fetcher(client);

        String baseUrl = "https://jsonplaceholder.typicode.com";
        List<LinkTask> tasks = List.of(
          new LinkTask(URI.create(baseUrl + "/")),
          new LinkTask(URI.create(baseUrl + "/albums")),
          new LinkTask(URI.create(baseUrl + "/posts")),
          new LinkTask(URI.create(baseUrl + "/comments"))
        );

        for (LinkTask task : tasks) {
            System.out.println("------------");
            f.setLinkTask(task);
            System.out.println(f.fetchPage().toString());
        }
    }
}
