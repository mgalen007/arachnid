package com.galen.arachnid.frontier;

import java.net.URI;
import java.util.List;

/**
 * What is kept about one crawled page. Everything a page may lack is null.
 *
 * @param status the HTTP status
 * @param redirect where the page redirects to, if it does
 * @param truncated whether the page was too long and only its start was read
 * @param links every crawlable link on the page, including links to other sites
 */
public record PageRecord(
        int status,
        String contentType,
        URI redirect,
        String title,
        String description,
        URI canonical,
        boolean noIndex,
        boolean truncated,
        List<URI> links) {

    /** A response that was not parsed, such as an image or an error page. */
    public static PageRecord unparsed(int status, String contentType, URI redirect) {
        return new PageRecord(status, contentType, redirect, null, null, null, false, false, List.of());
    }
}
