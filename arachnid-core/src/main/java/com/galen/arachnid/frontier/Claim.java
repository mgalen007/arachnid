package com.galen.arachnid.frontier;

/**
 * A link handed out to be fetched.
 *
 * @param attempt 1 for the first fetch of this URL, 2 for the first retry, and so on
 */
public record Claim(Link link, int attempt) {}
