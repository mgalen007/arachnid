package fetcher;

import links.LinkTask;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Optional;

public class Fetcher {
    private LinkTask link;
    private final HttpClient client;

    public Fetcher(LinkTask link, HttpClient client) {
        this.link = link;
        this.client = client;
    }

    public Result fetchPage(String link) { // throws IllegalArgumentException with an invalid link
        HttpRequest request = HttpRequest.newBuilder(URI.create(link))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Arachnid/0.1 (+mailto:hyllusx@gmail.com)")
                .GET()
                .build();

        ResultBuilder rb = new ResultBuilder();

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            rb.statusCode(response.statusCode())
                    .body(response.body())
                    .requestedUrl(link);

            Optional<String> location = response.headers().firstValue("Location");
            location.ifPresent(l -> rb.location(URI.create(l)));

            return rb.build();

        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            return rb.statusCode(0).requestedUrl(link).errorMessage("Interrupted").build();

        } catch(HttpConnectTimeoutException e) {
            System.out.println("Connection timed out");
            return rb.statusCode(0).requestedUrl(link).errorMessage("Connection Timeout").build();

        } catch(HttpTimeoutException e) {
            System.out.println("Response timed out");
            return rb.statusCode(0).requestedUrl(link).errorMessage("Response Timeout").build();

        } catch(IOException e) {
            System.out.println("Request failed");
            return rb.statusCode(0).requestedUrl(link).errorMessage("Request Failed").build();

        } catch(IllegalArgumentException e) {
            return rb.statusCode(400).requestedUrl(link).errorMessage(e.getMessage()).build();
        }
    }
}
