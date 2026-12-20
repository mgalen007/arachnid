package com.galen.arachnid.fetch;

import java.net.URI;

/**
 * The server answered, with any status code.
 *
 * @param location the absolute redirect target, or null if there is no usable one
 */
public record FetchSuccess(URI requestedUrl, int statusCode, String body, URI location) implements FetchResult {
}
