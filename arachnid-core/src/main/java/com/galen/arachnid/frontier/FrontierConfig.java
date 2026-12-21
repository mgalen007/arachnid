package com.galen.arachnid.frontier;

import java.net.URI;

/**
 * The limits of one crawl.
 *
 * @param maxDepth the most links to follow from the seed; 0 crawls only the seed
 * @param maxPages the most URLs the crawl may ever queue, including the seed
 */
public record FrontierConfig(URI seed, int maxDepth, int maxPages) {
    public FrontierConfig {
        if (maxDepth < 0) {
            throw new IllegalArgumentException("maxDepth must be 0 or more");
        }
        if (maxPages < 1) {
            throw new IllegalArgumentException("maxPages must be 1 or more");
        }
    }
}
