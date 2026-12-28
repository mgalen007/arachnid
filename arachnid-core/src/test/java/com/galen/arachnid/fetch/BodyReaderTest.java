package com.galen.arachnid.fetch;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.Flow;
import org.junit.jupiter.api.Test;

class BodyReaderTest {
    /** Over HTTP/2, Java reports a cancelled download as an error. The JDK has no HTTP/2 server to test this with. */
    @Test
    void keepsTheStartOfALongBodyWhenCancellingFails() {
        BodyReader reader = new BodyReader(3, true);
        reader.onSubscribe(new Flow.Subscription() {
            @Override
            public void request(long count) {}

            @Override
            public void cancel() {
                reader.onError(new IOException("Stream cancelled"));
            }
        });

        reader.onNext(List.of(ByteBuffer.wrap(new byte[] {1, 2, 3, 4})));

        BodyReader.Body body = reader.getBody().toCompletableFuture().join();
        assertArrayEquals(new byte[] {1, 2, 3}, body.bytes());
        assertTrue(body.truncated());
    }
}
