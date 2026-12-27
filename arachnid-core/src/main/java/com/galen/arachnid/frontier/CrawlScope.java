package com.galen.arachnid.frontier;

import java.net.URI;

/**
 * Decides which URLs belong to the site being crawled: the seed's exact host, where a leading "www." makes no
 * difference. HTTP and HTTPS count as the same site. A non-default port must match.
 */
public final class CrawlScope {
    private final String site;

    private CrawlScope(String site) {
        this.site = site;
    }

    public static CrawlScope of(URI seed) {
        URI normalized = UrlNormalizer.normalize(seed)
                .orElseThrow(() -> new IllegalArgumentException("Seed is not a crawlable URL: " + seed));
        return new CrawlScope(site(normalized));
    }

    public boolean allows(URI url) {
        return UrlNormalizer.normalize(url).filter(this::allowsNormalized).isPresent();
    }

    /** A faster {@link #allows(URI)} for a URL that is already normalized. */
    public boolean allowsNormalized(URI url) {
        return site(url).equals(site);
    }

    /** The host and any non-default port of a normalized URL. */
    private static String site(URI url) {
        String host = url.getHost().startsWith("www.") ? url.getHost().substring(4) : url.getHost();
        return url.getPort() == -1 ? host : host + ":" + url.getPort();
    }
}
