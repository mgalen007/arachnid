package com.galen.arachnid.frontier;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CrawlScopeTest {

    @ParameterizedTest
    @CsvSource({
        "http://example.com/, http://example.com/a, true",
        "http://example.com/, https://EXAMPLE.com:443/a, true",
        "http://example.com/, http://www.example.com/a, true",
        "http://www.example.com/, http://example.com/a, true",
        "http://example.com/, http://blog.example.com/, false",
        "http://blog.example.com/, http://example.com/, false",
        "http://example.com/, http://example.com.evil.test/, false",
        "http://example.com/, http://other.com/, false",
        "http://example.com/, http://example.com:8080/, false",
        "http://example.com:8080/, http://example.com:8080/a, true",
        "http://example.com:8080/, http://example.com:9090/a, false",
        "http://bücher.de/, http://xn--bcher-kva.de/a, true",
        "http://example.com/, mailto:a@example.com, false",
    })
    void staysOnTheSeedHost(String seed, String url, boolean allowed) {
        assertEquals(allowed, CrawlScope.of(URI.create(seed)).allows(URI.create(url)));
    }
}
