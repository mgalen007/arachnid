import java.net.URI;

public class Result {
    private final Integer statusCode;
    private final URI requestedUrl;
    private final String body;
    private final URI location;
    private final String errorMessage;

    public String toString() {
        return "Result(\n" +
                "\tStatus code: " + statusCode + "," +
                "\n\tRequested URL: " + requestedUrl + "," +
                "\n\tLocation: " + location + "," +
                "\n\tError Message: " + errorMessage + "," +
                "\n\tBody: " + body +
                "\n)";
    }

    private Result(Builder builder) {
        this.statusCode = builder.statusCode;
        this.requestedUrl = builder.requestedUrl;
        this.body = builder.body;
        this.location = builder.location;
        this.errorMessage = builder.errorMessage;
    }

    public static class Builder {
        private Integer statusCode;
        private URI requestedUrl;
        private String body;
        private URI location;
        private String errorMessage;

        public Builder statusCode(int statusCode) {
            this.statusCode = statusCode;
            return this;
        }

        public Builder requestedUrl(String requestedUrl) {
            if (requestedUrl == null) throw new IllegalArgumentException("Invalid requested URL");
            this.requestedUrl = URI.create(requestedUrl);
            return this;
        }

        public Builder body(String body) {
            this.body = body;
            return this;
        }

        public Builder location(String location) {
            this.location = URI.create(location);
            return this;
        }

        public Builder errorMessage(String errorMessage) {
            this.errorMessage = errorMessage;
            return this;
        }

        public Result build() {
            if (this.statusCode == null || this.requestedUrl == null) {
                throw new IllegalArgumentException("Result should have statusCode and requestedUrl");
            }

            if (this.statusCode == 0 && this.errorMessage == null) {
                throw new IllegalArgumentException("Non-OK results should have an error message");
            }

            if (this.body != null && this.errorMessage != null) {
                throw new IllegalArgumentException("Failed results don't have a body");
            }

            return new Result(this);
        }
    }
}