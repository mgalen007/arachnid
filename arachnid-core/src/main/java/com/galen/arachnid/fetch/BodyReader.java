package com.galen.arachnid.fetch;

import java.io.ByteArrayOutputStream;
import java.net.http.HttpResponse.BodySubscriber;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

/** Reads a body up to a limit, then stops the download. */
final class BodyReader implements BodySubscriber<BodyReader.Body> {
    record Body(byte[] bytes, boolean truncated) {}

    private final int limit;
    private final boolean keep;
    private final CompletableFuture<Body> result = new CompletableFuture<>();
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private Flow.Subscription subscription;
    private int size;

    /** @param keep false to throw the bytes away */
    BodyReader(int limit, boolean keep) {
        this.limit = limit;
        this.keep = keep;
    }

    @Override
    public CompletionStage<Body> getBody() {
        return result;
    }

    @Override
    public void onSubscribe(Flow.Subscription newSubscription) {
        subscription = newSubscription;
        subscription.request(Long.MAX_VALUE);
    }

    @Override
    public void onNext(List<ByteBuffer> buffers) {
        if (result.isDone()) {
            return;
        }
        for (ByteBuffer buffer : buffers) {
            byte[] chunk = new byte[Math.min(buffer.remaining(), limit - size)];
            buffer.get(chunk);
            size += chunk.length;
            if (keep) {
                bytes.writeBytes(chunk);
            }
            if (buffer.hasRemaining()) {
                // The result comes first, because cancelling an HTTP/2 stream makes an unfinished request fail.
                result.complete(new Body(bytes.toByteArray(), true));
                subscription.cancel();
                return;
            }
        }
    }

    @Override
    public void onError(Throwable error) {
        result.completeExceptionally(error);
    }

    @Override
    public void onComplete() {
        result.complete(new Body(bytes.toByteArray(), false));
    }
}
