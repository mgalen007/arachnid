package fetcher;

import links.LinkTask;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;

public class Fetcher implements Supplier<Result> {
    private LinkTask linkTask;
    private final HttpClient client;

    public Fetcher(LinkTask linkTask, HttpClient client) {
        this.linkTask = linkTask;
        this.client = client;
    }

    public Fetcher(HttpClient client) {
        this.client = client;
    }

    public Result fetchPage() {
        if (this.linkTask == null) throw new IllegalArgumentException("No link task provided");

        URI url = linkTask.getUrl();
        HttpRequest request = HttpRequest.newBuilder(this.linkTask.getUrl())
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Arachnid/0.1 (+mailto:hyllusx@gmail.com)")
                .GET()
                .build();

        ResultBuilder rb = new ResultBuilder();

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            rb.statusCode(response.statusCode())
                    .body(response.body())
                    .requestedUrl(url);

            Optional<String> location = response.headers().firstValue("Location");
            location.ifPresent(l -> rb.location(URI.create(l)));

            return rb.build();

        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            return rb.statusCode(0).requestedUrl(url).errorMessage("Interrupted").build();

        } catch(HttpConnectTimeoutException e) {
            System.out.println("Connection timed out");
            return rb.statusCode(0).requestedUrl(url).errorMessage("Connection Timeout").build();

        } catch(HttpTimeoutException e) {
            System.out.println("Response timed out");
            return rb.statusCode(0).requestedUrl(url).errorMessage("Response Timeout").build();

        } catch(IOException e) {
            System.out.println("Request failed");
            return rb.statusCode(0).requestedUrl(url).errorMessage("Request Failed").build();

        } catch(IllegalArgumentException e) {
            return rb.statusCode(400).requestedUrl(url).errorMessage(e.getMessage()).build();
        }
    }

    public void setLinkTask(LinkTask linkTask) {
        this.linkTask = linkTask;
    }

    @Override
    public Result get() {
        return fetchPage();
    }
}
