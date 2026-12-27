package com.galen.arachnid.crawl;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Test;

class SitemapTest {
    private static final URI A = URI.create("https://example.com/a?x=1&y=2");
    private static final String PAGES = """
            <?xml version="1.0" encoding="UTF-8"?>
            <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9" xmlns:image="http://example.com/image">
              <url>
                <image:image><image:loc>https://example.com/a.png</image:loc></image:image>
                <loc> https://example.com/a?x=1&amp;y=2 </loc>
              </url>
              <url><loc>not a url</loc></url>
              <url><loc>/relative</loc></url>
            </urlset>
            """;

    @Test
    void readsPagesButNotImages() {
        assertEquals(new Sitemap(List.of(A), List.of()), parse(PAGES));
    }

    @Test
    void readsAnIndex() {
        assertEquals(
                new Sitemap(List.of(), List.of(A)),
                parse("<sitemapindex><sitemap><loc>https://example.com/a?x=1&amp;y=2</loc></sitemap></sitemapindex>"));
    }

    @Test
    void readsCompressedFiles() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) {
            gzip.write(PAGES.getBytes(StandardCharsets.UTF_8));
        }

        assertEquals(List.of(A), Sitemap.parse(bytes.toByteArray()).pages());
    }

    @Test
    void keepsWhatComesBeforeAnError() {
        String cut = PAGES.substring(0, PAGES.indexOf("<url><loc>/relative"));

        assertEquals(List.of(A), parse(cut).pages());
        assertEquals(new Sitemap(List.of(), List.of()), parse("<html><p>Not found"));
        assertEquals(new Sitemap(List.of(), List.of()), parse(""));
    }

    @Test
    void doesNotLoadExternalEntities() {
        String attack = """
                <!DOCTYPE urlset [<!ENTITY x SYSTEM "file:///etc/hostname">]>
                <urlset><url><loc>https://example.com/&x;</loc></url></urlset>
                """;

        assertEquals(List.of(), parse(attack).pages());
    }

    private static Sitemap parse(String xml) {
        return Sitemap.parse(xml.getBytes(StandardCharsets.UTF_8));
    }
}
