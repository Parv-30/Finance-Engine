package com.financeengine.filings.internal.fetch;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RobotsRulesTest {

    private static boolean allows(String robots, String path) {
        return RobotsRules.parse(robots, "finance-engine").allows(path);
    }

    @ParameterizedTest
    @CsvSource({
        "/private,          /private/a.pdf,            false",
        "/private,          /public/private,           true",
        "/*.pdf,            /a/b.pdf,                  false",
        "/*.pdf,            /a/b.pdf?x=1,              false",
        "/*.pdf$,           /a/b.pdf,                  false",
        "/*.pdf$,           /a/b.pdf?x=1,              true",
        "*.pdf,             /a/b.pdf,                  false",
        "*/company-info/,   /x/company-info/y,         false",
        "*/company-info/,   /x/company-information,    true",
        "/a*b*c$,           /a-b-b-c,                  false",
        "/a*b*c$,           /a-c-b,                    true",
        "/ab*ba$,           /aba,                      true",
        "/exact$,           /exact,                    false",
        "/exact$,           /exactly,                  true",
        "/a%2fb,            /a%2Fb,                    false",
        "/%7Ejo,            /~jo,                      false",
        "/~jo,              /%7ejo,                    false",
        "/caf\u00e9,        /caf%C3%A9,                false",
        "/A,                /a,                        true"
    })
    void matchesPathsWithWildcardsAndAnEndMark(String pattern, String path, boolean allowed) {
        assertThat(allows("User-agent: *\nDisallow: " + pattern, path)).isEqualTo(allowed);
    }

    @Test
    void mergesRepeatedGroupsForEveryone() {
        String robots = "User-agent: *\nAllow: /\n\nUser-agent: other\nDisallow: /o\n\n"
                + "User-agent: *\nDisallow: /homeloans-cug\n";

        assertThat(allows(robots, "/homeloans-cug")).isFalse();
        assertThat(allows(robots, "/o")).isTrue();
        assertThat(allows(robots, "/reports")).isTrue();
    }

    @Test
    void keepsAGroupOpenOverBlankLinesCommentsAndOtherLines() {
        String robots = "\uFEFFuser-AGENT : *   # everyone\r\n\r\nDisallow: /a\r\n\r\n# more\r\n"
                + "Sitemap: https://investor.example/map.xml\r\nDISALLOW: /b # this too\r\n";

        assertThat(allows(robots, "/a")).isFalse();
        assertThat(allows(robots, "/b")).isFalse();
    }

    @Test
    void readsSeveralAgentsAtTheHeadOfOneGroup() {
        String robots = "User-agent: other\nUser-agent: Finance-Engine/2.0\nDisallow: /a\n";

        assertThat(allows(robots, "/a")).isFalse();
    }

    @Test
    void takesTheLongestRuleAndAllowOnATie() {
        String robots = "User-agent: *\nDisallow: /a\nAllow: /a/open\nDisallow: /b\nAllow: /b\n";

        assertThat(allows(robots, "/a/shut")).isFalse();
        assertThat(allows(robots, "/a/open")).isTrue();
        assertThat(allows(robots, "/b")).isTrue();
    }

    @Test
    void obeysBothItsOwnGroupAndTheGroupForEveryone() {
        String robots = "User-agent: *\nDisallow: /everyone\n\nUser-agent: finance-engine\n"
                + "Allow: /\nDisallow: /ours\n";

        assertThat(allows(robots, "/everyone")).isFalse();
        assertThat(allows(robots, "/ours")).isFalse();
        assertThat(allows(robots, "/else")).isTrue();
    }

    @Test
    void forbidsNothingForAnEmptyRuleAnEmptyFileOrAnotherAgent() {
        assertThat(allows("User-agent: *\nDisallow:\n", "/a")).isTrue();
        assertThat(allows("", "/a")).isTrue();
        assertThat(allows("Disallow: /\n", "/a")).isTrue();
        assertThat(allows("User-agent: finance\nDisallow: /\n", "/a")).isTrue();
    }

    @Test
    void takesTheLongerCrawlDelayOfTheGroupsThatApply() {
        String robots = "User-agent: *\nCrawl-delay: 20\n\nUser-agent: finance-engine\nCrawl-delay: 12.5\n\n"
                + "User-agent: other\nCrawl-delay: 500\n";

        assertThat(RobotsRules.parse(robots, "finance-engine").crawlDelay()).isEqualTo(Duration.ofSeconds(20));
        assertThat(RobotsRules.parse("User-agent: *\nCrawl-delay: 12.5", "finance-engine").crawlDelay())
                .isEqualTo(Duration.ofMillis(12_500));
        assertThat(RobotsRules.parse("User-agent: *\nCrawl-delay: soon", "finance-engine").crawlDelay())
                .isEqualTo(Duration.ZERO);
        assertThat(RobotsRules.parse("User-agent: *\nCrawl-delay: 999999999999999999999", "finance-engine")
                .crawlDelay()).isGreaterThan(Duration.ofSeconds(60));
    }
}
