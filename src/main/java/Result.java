import java.net.URI;

public class Result {
    private final int status;
    private final URI finalUrl;
    private final String body;

    public Result(int status, URI finalUrl, String body) {
        this.status = status;
        this.finalUrl = finalUrl;
        this.body = body;
    }

    public String toString() {
        return "Result(\n" +
                "Status code: " +
                status + "\n" +
                "Final URL: " +
                finalUrl + "\n" +
                "Body: " +
                body + "\n" +
                ")";
    }
}
