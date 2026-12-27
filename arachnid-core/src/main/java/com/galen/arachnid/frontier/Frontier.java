package com.galen.arachnid.frontier;

import java.net.URI;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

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

    /** Takes up to {@code max} pending links that are due, shallowest first, and marks them in progress. */
    List<Claim> claim(int max);

    /**
     * Saves a claimed page, marks it done and queues the links found on it, all in one step. Does nothing if the URL is
     * not in progress.
     */
    void complete(URI url, PageRecord page, Collection<Link> discovered);

    /** Marks a claimed URL as failed for good. Does nothing if the URL is not in progress. */
    void fail(URI url, String reason);

    /** Puts a claimed URL back in the queue, to be claimed no earlier than {@code due}. */
    void retry(URI url, Instant due);

    /** When the next pending link may be claimed, which can be in the past. Empty if nothing is pending. */
    Optional<Instant> nextDue();

    /** Whether {@link #markSitemapsRead()} was called, in this run or an earlier one. */
    boolean sitemapsRead();

    void markSitemapsRead();

    FrontierStats stats();

    FrontierConfig config();

    @Override
    void close();
}
