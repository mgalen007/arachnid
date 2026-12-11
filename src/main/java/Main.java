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

    public static Result fetchPage(String url) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Arachnid/0.1 (+mailto:hyllusx@gmail.com)")
                .GET()
                .build();

        Result.Builder rb = new Result.Builder();

        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            rb.statusCode(response.statusCode())
              .body(response.body())
              .requestedUrl(url);

            String location = response.headers().firstValue("Location").orElse(null);
            if (location != null) rb.location(location);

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

    public static void main(String[] args) {
        Result result = fetchPage("https://jsonplaceholder.typicode.com/doesnotexist");
        System.out.println(result.toString());
    }
}
