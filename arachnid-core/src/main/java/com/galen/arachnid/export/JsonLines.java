package com.galen.arachnid.export;

import com.galen.arachnid.frontier.CrawledPage;
import com.galen.arachnid.frontier.PageRecord;
import java.io.IOException;
import java.net.URI;
import java.util.List;

/** Writes pages as JSON, one object per line. Every line has the same fields, and missing values are null. */
public final class JsonLines {
    private JsonLines() {}

    public static void write(CrawledPage crawled, Appendable out) throws IOException {
        PageRecord page = crawled.page();
        boolean ok = page != null;
        out.append("{\"url\":");
        string(crawled.url(), out);
        out.append(",\"status\":").append(ok ? Integer.toString(page.status()) : "null");
        out.append(",\"depth\":").append(Integer.toString(crawled.depth()));
        field("contentType", ok ? page.contentType() : null, out);
        field("redirect", ok ? page.redirect() : null, out);
        field("title", ok ? page.title() : null, out);
        field("description", ok ? page.description() : null, out);
        field("canonical", ok ? page.canonical() : null, out);
        out.append(",\"noIndex\":").append(Boolean.toString(ok && page.noIndex()));
        out.append(",\"truncated\":").append(Boolean.toString(ok && page.truncated()));
        out.append(",\"links\":[");
        List<URI> links = ok ? page.links() : List.of();
        for (int i = 0; i < links.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            string(links.get(i), out);
        }
        out.append(']');
        field("error", crawled.error(), out);
        out.append("}\n");
    }

    private static void field(String name, Object value, Appendable out) throws IOException {
        out.append(",\"").append(name).append("\":");
        string(value, out);
    }

    private static void string(Object value, Appendable out) throws IOException {
        if (value == null) {
            out.append("null");
            return;
        }
        out.append('"');
        // Half of a surrogate pair cannot be written as UTF-8, so codePoints() is needed to spot it.
        for (int c : value.toString().codePoints().toArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", c));
                    } else if (c >= 0xD800 && c <= 0xDFFF) {
                        out.append("\\ufffd");
                    } else {
                        out.append(Character.toString(c));
                    }
                }
            }
        }
        out.append('"');
    }
}
