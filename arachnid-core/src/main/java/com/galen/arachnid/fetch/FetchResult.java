package com.galen.arachnid.fetch;

import java.net.URI;

/** The outcome of fetching one URL. */
public sealed interface FetchResult permits FetchSuccess, FetchFailure {
    URI requestedUrl();
}
