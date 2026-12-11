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
        Result errorResult = new Result(500, URI.create(url), null);

        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", "Arachnid/0.1 (+mailto:hyllusx@gmail.com)")
                .GET()
                .build();

        try {

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Result(response.statusCode(), response.uri(), response.body());

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            return errorResult;

        } catch (IOException e) {

            if (e instanceof HttpConnectTimeoutException) {
                System.out.println("Connection timeout");

                return errorResult;
            } else if (e instanceof HttpTimeoutException) {
                System.out.println("Response timeout");

                return errorResult;
            } else {
                System.out.printf("Request failed: " + e.getMessage());

                return errorResult;
            }

        }
    }

    public static void main(String[] args) {
        Result result = fetchPage("https://jsonplaceholder.typicode.com");
        System.out.println(result.toString());
    }
}
