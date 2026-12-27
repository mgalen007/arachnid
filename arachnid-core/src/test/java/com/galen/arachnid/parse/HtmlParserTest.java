package com.galen.arachnid.parse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HtmlParserTest {
    private static final URI PAGE = URI.create("http://example.com/docs/page");

    @ParameterizedTest
    @CsvSource(
            delimiter = ';',
            value = {
                "other; http://example.com/docs/other",
                "../up; http://example.com/up",
                "/root?b=2&a=1; http://example.com/root?b=2&a=1",
                "//other.com/x; http://other.com/x",
                "#top; http://example.com/docs/page",
                "  /padded  ; http://example.com/padded",
                "/a b; http://example.com/a%20b",
                "/a|b{c}; http://example.com/a%7Cb%7Bc%7D",
                "/s?q=100%; http://example.com/s?q=100%25",
                "/list?id[]=1; http://example.com/list?id[]=1",
                "/a[1]; http://example.com/a%5B1%5D",
                "/x#a#b; http://example.com/x",
                "/café; http://example.com/caf%C3%A9",
                "http://bücher.de/a b; http://xn--bcher-kva.de/a%20b",
                "http://[::1]:8080/a; http://[::1]:8080/a",
            })
    void resolvesLinks(String href, String expected) {
        assertEquals(
                List.of(URI.create(expected)),
                parse("<a href=\"" + href + "\">x</a>").links());
    }

    @ParameterizedTest
    @CsvSource({"javascript:void(0)", "mailto:a@example.com", "tel:+100", "http://[broken", "http://", "data:,x"})
    void skipsLinksThatCannotBeCrawled(String href) {
        assertEquals(List.of(), parse("<a href=\"" + href + "\">x</a>").links());
    }

    @Test
    void listsEachLinkOnceInPageOrder() {
        ParsedPage page = parse("""
                <link href="/style.css"><img src="/image.png"><script src="/app.js"></script>
                <a href="/b">b</a>
                <map><area href="/a"></map>
                <a href="/b#again">b</a>
                """);

        assertEquals(List.of(url("/b"), url("/a")), page.links());
    }

    @Test
    void honoursBaseHref() {
        ParsedPage page = parse("<base href=\"/other/\"><a href=\"x\">x</a>");

        assertEquals(List.of(url("/other/x")), page.links());
    }

    @Test
    void extractsMetadata() {
        ParsedPage page = parse("""
                <html><head>
                <title>  A
                   title </title>
                <meta name="Description" content=" About this ">
                <meta name="ROBOTS" content="NOINDEX, NoFollow">
                <link rel="Canonical" href="/canonical">
                </head></html>
                """);

        assertEquals("A title", page.title());
        assertEquals("About this", page.description());
        assertEquals(url("/canonical"), page.canonical());
        assertTrue(page.noIndex());
        assertTrue(page.noFollow());
    }

    @Test
    void leavesMissingMetadataEmpty() {
        ParsedPage page = parse("<p>unclosed <div><a href=");

        assertNull(page.title());
        assertNull(page.description());
        assertNull(page.canonical());
        assertFalse(page.noIndex());
        assertFalse(page.noFollow());
    }

    @Test
    void detectsTheCharsetOnlyIfTheServerDoesNotNameOne() {
        byte[] html = "<meta charset=iso-8859-1><title>caf\u00e9</title>".getBytes(StandardCharsets.ISO_8859_1);

        assertEquals("caf\u00e9", HtmlParser.parse(PAGE, html, null).title());
        assertEquals("caf\ufffd", HtmlParser.parse(PAGE, html, "UTF-8").title());
    }

    private static ParsedPage parse(String html) {
        return HtmlParser.parse(PAGE, html.getBytes(StandardCharsets.UTF_8), "UTF-8");
    }

    private static URI url(String path) {
        return URI.create("http://example.com" + path);
    }
}
