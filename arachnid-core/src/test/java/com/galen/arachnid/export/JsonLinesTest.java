package com.galen.arachnid.export;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.galen.arachnid.frontier.CrawledPage;
import com.galen.arachnid.frontier.PageRecord;
import java.io.IOException;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonLinesTest {
    private static final URI URL = URI.create("https://example.com/");

    @Test
    void writesAPage() throws IOException {
        PageRecord page = new PageRecord(
                200,
                "text/html",
                null,
                "Home",
                null,
                URL,
                true,
                false,
                List.of(URI.create("https://example.com/a"), URI.create("https://example.com/b")));

        assertEquals(
                "{\"url\":\"https://example.com/\",\"status\":200,\"depth\":2,\"contentType\":\"text/html\","
                        + "\"redirect\":null,\"title\":\"Home\",\"description\":null,"
                        + "\"canonical\":\"https://example.com/\",\"noIndex\":true,\"truncated\":false,"
                        + "\"links\":[\"https://example.com/a\",\"https://example.com/b\"],\"error\":null}\n",
                write(new CrawledPage(URL, 2, page, null)));
    }

    @Test
    void writesAFailedPageWithTheSameFields() throws IOException {
        assertEquals(
                "{\"url\":\"https://example.com/\",\"status\":null,\"depth\":0,\"contentType\":null,"
                        + "\"redirect\":null,\"title\":null,\"description\":null,\"canonical\":null,"
                        + "\"noIndex\":false,\"truncated\":false,\"links\":[],\"error\":\"HTTP 503\"}\n",
                write(new CrawledPage(URL, 0, null, "HTTP 503")));
    }

    @Test
    void escapesText() throws IOException {
        String line = write(new CrawledPage(URL, 0, null, "\"a\\b\"\n\t\u0001 caf\u00e9 \ud83d\ude00 \ud83d"));

        assertEquals(
                "\"\\\"a\\\\b\\\"\\n\\t\\u0001 caf\u00e9 \ud83d\ude00 \\ufffd\"}\n",
                line.substring(line.indexOf("\"error\":") + 8));
    }

    private static String write(CrawledPage page) throws IOException {
        StringBuilder out = new StringBuilder();
        JsonLines.write(page, out);
        return out.toString();
    }
}
