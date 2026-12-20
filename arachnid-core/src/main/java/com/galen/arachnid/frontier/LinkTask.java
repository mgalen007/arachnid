package com.galen.arachnid.frontier;

import java.net.URI;
import java.util.UUID;

public class LinkTask {
    private final UUID id;
    private final URI url;
    private boolean done;

    public LinkTask(URI url) {
        this.url = url;
        this.id = UUID.randomUUID();
        this.done = false;
    }

    public synchronized void markDone() {
        this.done = true;
    }

    public synchronized boolean done() {
        return done;
    }

    public URI getUrl() {
        return url;
    }

    public UUID getId() {
        return id;
    }
}
