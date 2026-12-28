package com.galen.arachnid.crawl;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.zip.GZIPInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** The addresses listed in a sitemap: pages, or further sitemaps if it is an index. */
record Sitemap(List<URI> pages, List<URI> sitemaps) {
    /** The limit set by the sitemap protocol, before compression. */
    static final int MAX_BYTES = 50 * 1024 * 1024;

    private static final XMLInputFactory XML = XMLInputFactory.newDefaultFactory();

    static {
        // Sitemaps come from strangers, so nothing in them may load files or other URLs.
        XML.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        XML.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    }

    /** Reads a sitemap, compressed or not. If it is broken, the addresses before the error are kept. */
    static Sitemap parse(byte[] file) {
        List<URI> pages = new ArrayList<>();
        List<URI> sitemaps = new ArrayList<>();
        try (InputStream content = open(file)) {
            XMLStreamReader reader = XML.createXMLStreamReader(content);
            Deque<String> parents = new ArrayDeque<>();
            while (reader.hasNext()) {
                int event = reader.next();
                if (event == XMLStreamConstants.END_ELEMENT) {
                    parents.pop();
                } else if (event == XMLStreamConstants.START_ELEMENT) {
                    // Image and video entries have a "loc" too, but under another parent.
                    if (reader.getLocalName().equals("loc") && "url".equals(parents.peek())) {
                        add(reader.getElementText(), pages);
                    } else if (reader.getLocalName().equals("loc") && "sitemap".equals(parents.peek())) {
                        add(reader.getElementText(), sitemaps);
                    } else {
                        parents.push(reader.getLocalName());
                    }
                }
            }
        } catch (IOException | XMLStreamException e) {
            // Keep what was read so far.
        }
        return new Sitemap(pages, sitemaps);
    }

    private static InputStream open(byte[] file) throws IOException {
        InputStream bytes = new ByteArrayInputStream(file);
        boolean compressed = file.length > 2 && file[0] == (byte) 0x1F && file[1] == (byte) 0x8B;
        // A small file can unpack to a huge one.
        return compressed ? new ByteArrayInputStream(new GZIPInputStream(bytes).readNBytes(MAX_BYTES)) : bytes;
    }

    private static void add(String text, List<URI> target) {
        try {
            URI url = new URI(text.strip());
            if (url.isAbsolute()) {
                target.add(url);
            }
        } catch (URISyntaxException e) {
            // Skip addresses that cannot be fetched anyway.
        }
    }
}
