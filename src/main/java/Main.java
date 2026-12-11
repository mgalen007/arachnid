import fetcher.Result;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;

public class Main {
    private static final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_2)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public static void main(String[] args) {
        System.out.println("--- Arachnid Web Crawler ---");
    }
}
