package com.galen.arachnid.fetch;

import java.net.URI;
import java.time.Duration;

/**
 * The server answered, with any status code.
 *
 * @param contentType the Content-Type header, or null if there is none
 * @param retryAfter how long the server asks to wait before the next request, or null if it does not say
 * @param body the content, which is empty if it was not wanted
 * @param truncated whether the body was cut off at the size limit
 * @param location the absolute redirect target, or null if there is no usable one
 */
public record FetchSuccess(
        URI requestedUrl,
        int statusCode,
        String contentType,
        Duration retryAfter,
        byte[] body,
        boolean truncated,
        URI location)
        implements FetchResult {}
