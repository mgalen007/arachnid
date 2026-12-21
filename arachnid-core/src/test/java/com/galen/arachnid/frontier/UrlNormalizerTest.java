package com.galen.arachnid.frontier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UrlNormalizerTest {

    @ParameterizedTest
    @CsvSource({
        "HTTP://Example.COM/Path, http://example.com/Path",
        "http://example.com, http://example.com/",
        "http://example.com:80/a, http://example.com/a",
        "https://example.com:443/a, https://example.com/a",
        "https://example.com:80/a, https://example.com:80/a",
        "http://example.com/a#section, http://example.com/a",
        "http://user:secret@example.com/a, http://example.com/a",
        "http://example.com/a/./b/../c, http://example.com/a/c",
        "http://example.com/../a, http://example.com/a",
        "http://example.com/a/b/.., http://example.com/a/",
        "http://example.com/a/, http://example.com/a/",
        "http://example.com/a//b, http://example.com/a//b",
        "http://example.com/a%2fb, http://example.com/a%2Fb",
        "http://example.com/%7Euser, http://example.com/~user",
        "http://example.com/a?b=2&a=1, http://example.com/a?b=2&a=1",
        "http://example.com/café, http://example.com/caf%C3%A9",
        "http://[::1]:8080/a, http://[::1]:8080/a",
        "http://bücher.de/, http://xn--bcher-kva.de/",
        "HTTPS://user@BÜCHER.de:8443/a, https://xn--bcher-kva.de:8443/a",
        "http://bücher.de:80, http://xn--bcher-kva.de/",
    })
    void normalizes(String input, String expected) {
        assertEquals(
                expected,
                UrlNormalizer.normalize(URI.create(input)).orElseThrow().toString());
        // A claimed URL is looked up by normalizing it again, so the result must not change.
        assertEquals(
                expected,
                UrlNormalizer.normalize(URI.create(expected)).orElseThrow().toString());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "mailto:a@example.com",
                "ftp://example.com/a",
                "/relative",
                "http:nohost",
                "http://my_host.com/",
                "http://my_hôst.com/"
            })
    void rejectsUncrawlableUrls(String input) {
        assertTrue(UrlNormalizer.normalize(URI.create(input)).isEmpty());
    }
}
