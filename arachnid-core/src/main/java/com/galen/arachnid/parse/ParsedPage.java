package com.galen.arachnid.parse;

import java.net.URI;
import java.util.List;

/**
 * What was extracted from one HTML page.
 *
 * @param title the title, or null if there is none
 * @param description the meta description, or null if there is none
 * @param canonical the canonical URL the page declares, or null if there is none
 * @param noIndex whether the page asks not to be indexed
 * @param noFollow whether the page asks for its links not to be followed
 * @param links every crawlable link, normalized, without repeats, in page order, including links to other sites
 */
public record ParsedPage(
        URI url, String title, String description, URI canonical, boolean noIndex, boolean noFollow, List<URI> links) {}
