package fetcher;

import java.net.URI;

public class ResultBuilder {
    private Integer statusCode;
    private URI requestedUrl;
    private String body;
    private URI location;
    private String errorMessage;

    public ResultBuilder statusCode(int statusCode) {
        this.statusCode = statusCode;
        return this;
    }

    public ResultBuilder requestedUrl(String requestedUrl) {
        if (requestedUrl == null) throw new IllegalArgumentException("Invalid requested URL");
        this.requestedUrl = URI.create(requestedUrl);
        return this;
    }

    public ResultBuilder body(String body) {
        this.body = body;
        return this;
    }

    public ResultBuilder location(URI location) {
        this.location = location;
        return this;
    }

    public ResultBuilder errorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
        return this;
    }

    public Result build() {
        if (this.statusCode == null || this.requestedUrl == null) {
            throw new IllegalArgumentException("fetcher.Result should have statusCode and requestedUrl");
        }

        if (this.statusCode == 0 && this.errorMessage == null) {
            throw new IllegalArgumentException("Non-OK results should have an error message");
        }

        if (this.body != null && this.errorMessage != null) {
            throw new IllegalArgumentException("Failed results don't have a body");
        }

        return new Result(this);
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public URI getRequestedUrl() {
        return requestedUrl;
    }

    public String getBody() {
        return body;
    }

    public URI getLocation() {
        return location;
    }

    public String getErrorMessage() {
        return errorMessage;
    }
}
