package com.galen.arachnid.frontier;

import java.net.URI;
import java.util.Collection;
import java.util.List;

/**
 * The queue of URLs to crawl and the record of those already seen. Implementations are safe to share between threads.
 */
public interface Frontier extends AutoCloseable {

    /**
     * Queues the links that are new, crawlable and within the limits.
     *
     * @return how many were added
     */
    int offer(Collection<Link> links);

    /** Takes up to {@code max} pending links, shallowest first, and marks them in progress. */
    List<Link> claim(int max);

    /** Marks a claimed URL as done. Does nothing if the URL is not in progress. */
    void complete(URI url);

    /** Marks a claimed URL as failed. Does nothing if the URL is not in progress. */
    void fail(URI url);

    FrontierStats stats();

    FrontierConfig config();

    @Override
    void close();
}
