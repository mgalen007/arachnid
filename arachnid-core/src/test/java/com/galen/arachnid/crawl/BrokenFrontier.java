package com.galen.arachnid.crawl;

import com.galen.arachnid.frontier.Claim;
import com.galen.arachnid.frontier.Frontier;
import com.galen.arachnid.frontier.FrontierConfig;
import com.galen.arachnid.frontier.FrontierException;
import com.galen.arachnid.frontier.FrontierStats;
import com.galen.arachnid.frontier.Link;
import com.galen.arachnid.frontier.PageRecord;
import java.net.URI;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Hands out pages but cannot save them, like a frontier on a full disk. */
record BrokenFrontier(Frontier frontier) implements Frontier {
    @Override
    public int offer(Collection<Link> links) {
        return frontier.offer(links);
    }

    @Override
    public List<Claim> claim(int max) {
        return frontier.claim(max);
    }

    @Override
    public void complete(URI url, PageRecord page, Collection<Link> discovered) {
        throw new FrontierException("disk full");
    }

    @Override
    public void fail(URI url, String reason) {
        throw new FrontierException("disk full");
    }

    @Override
    public void retry(URI url, Instant due) {
        throw new FrontierException("disk full");
    }

    @Override
    public Optional<Instant> nextDue() {
        return frontier.nextDue();
    }

    @Override
    public boolean sitemapsRead() {
        return frontier.sitemapsRead();
    }

    @Override
    public void markSitemapsRead() {
        frontier.markSitemapsRead();
    }

    @Override
    public FrontierStats stats() {
        return frontier.stats();
    }

    @Override
    public FrontierConfig config() {
        return frontier.config();
    }

    @Override
    public void close() {
        frontier.close();
    }
}
