package com.galen.arachnid.crawl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.galen.arachnid.frontier.UrlNormalizer;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RobotsRulesTest {
    @ParameterizedTest
    @CsvSource({
        "/fish, /fish, true",
        "/fish, /fish/salmon.html, true",
        "/fish, /fishheads?id=1, true",
        "/fish, /Fish, false",
        "/fish, /catfish, false",
        "/fish/, /fish, false",
        "/*.php, /folder/index.php?x=1, true",
        "/*.php, /, false",
        "/*.php$, /a.php, true",
        "/*.php$, /a.php?x=1, false",
        "/*.php$, /a.php.php, true",
        "/fish*.php, /fishheads/cat.php, true",
        "/exact$, /exact, true",
        "/exact$, /exactly, false",
        "/a*a$, /a, false",
        "/*?print=, /page?print=1, true",
        "/caf\u00e9, /caf%C3%A9, true",
        "/%7euser, /~user, true",
        "/a%2fb, /a/b, false",
        "fish, /fish, false"
    })
    void matchesPatterns(String pattern, String path, boolean blocked) {
        assertEquals(!blocked, allows("User-agent: *\nDisallow: " + pattern, path));
    }

    @Test
    void longestRuleWinsAndAllowWinsTies() {
        String robots = """
                User-agent: *
                Disallow: /
                Allow: /docs
                Disallow: /docs/private
                Allow: /docs/private
                """;

        assertFalse(allows(robots, "/other"));
        assertTrue(allows(robots, "/docs/page"));
        assertTrue(allows(robots, "/docs/private"));
    }

    @Test
    void ownGroupReplacesTheGeneralOne() {
        String robots = """
                User-agent: *
                Disallow: /
                User-agent: other
                User-agent: ARACHNID/2.0 # shared group
                Disallow: /a

                User-agent: arachnid
                Disallow: /b
                """;

        assertTrue(allows(robots, "/c"));
        assertFalse(allows(robots, "/a"));
        assertFalse(allows(robots, "/b"));
    }

    @Test
    void ownGroupWithoutRulesAllowsEverything() {
        assertTrue(allows("User-agent: arachnid\nDisallow:\n\nUser-agent: *\nDisallow: /", "/a"));
    }

    @Test
    void doesNotApplyRulesForOtherCrawlers() {
        assertTrue(allows("Disallow: /\nUser-agent: arachnidbot\nDisallow: /", "/a"));
    }

    @Test
    void readsDelayAndSitemaps() {
        RobotsRules rules = RobotsRules.parse("""
                \uFEFFUser-Agent : *
                crawl-delay: 1.5
                Sitemap: https://example.com/a.xml
                Sitemap: not a url
                Disallow: /x
                """, "Arachnid");

        assertEquals(Duration.ofMillis(1500), rules.crawlDelay());
        assertEquals(List.of(URI.create("https://example.com/a.xml")), rules.sitemaps());
        assertFalse(rules.allows(URI.create("https://example.com/x")));
        assertEquals(
                Duration.ZERO,
                RobotsRules.parse("User-agent: *\nCrawl-delay: NaN", "Arachnid").crawlDelay());
    }

    private static boolean allows(String robots, String path) {
        URI url = UrlNormalizer.normalize(URI.create("https://example.com" + path))
                .orElseThrow();
        return RobotsRules.parse(robots, "Arachnid").allows(url);
    }
}
