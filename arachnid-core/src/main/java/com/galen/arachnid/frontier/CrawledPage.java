package com.galen.arachnid.frontier;

import java.net.URI;

/**
 * A page the crawler is finished with.
 *
 * @param page what was found, or null if the page failed
 * @param error why the page failed, or null if it did not
 */
public record CrawledPage(URI url, int depth, PageRecord page, String error) {}
