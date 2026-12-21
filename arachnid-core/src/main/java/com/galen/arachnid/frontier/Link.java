package com.galen.arachnid.frontier;

import java.net.URI;

/** A URL to crawl and the number of links followed from the seed to reach it. */
public record Link(URI url, int depth) {}
