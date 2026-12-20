package com.galen.arachnid.fetch;

import java.net.URI;

/** No complete response was received. */
public record FetchFailure(URI requestedUrl, Kind kind, String message) implements FetchResult {

    public enum Kind {
        INVALID_URL,
        UNSUPPORTED_SCHEME,
        CONNECT_TIMEOUT,
        RESPONSE_TIMEOUT,
        IO,
        INTERRUPTED
    }
}
