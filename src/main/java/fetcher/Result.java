package fetcher;

import java.net.URI;

public class Result {
    private final Integer statusCode;
    private final URI requestedUrl;
    private final String body;
    private final URI location;
    private final String errorMessage;

    public String toString() {
        return "fetcher.Result(\n" +
                "\tStatus code: " + statusCode + "," +
                "\n\tRequested URL: " + requestedUrl + "," +
                "\n\tLocation: " + location + "," +
                "\n\tError Message: " + errorMessage + "," +
                "\n\tBody: " + body +
                "\n)";
    }

    public Result(ResultBuilder builder) {
        this.statusCode = builder.getStatusCode();
        this.requestedUrl = builder.getRequestedUrl();
        this.body = builder.getBody();
        this.location = builder.getLocation();
        this.errorMessage = builder.getErrorMessage();
    }
}