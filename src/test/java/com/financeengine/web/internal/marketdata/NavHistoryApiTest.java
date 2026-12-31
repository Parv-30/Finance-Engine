package com.financeengine.web.internal.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.Scheme;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class NavHistoryApiTest {

    private static final String SCHEMES = "/api/v1/marketdata/schemes";
    private static final String NAVS = "/api/v1/marketdata/navs";

    private final List<String> asked = new ArrayList<>();
    private boolean broken;

    private final NavHistory history = new NavHistory() {
        @Override
        public List<Scheme> search(String text, int limit) {
            if (broken) {
                throw new IllegalStateException("jdbc connection refused");
            }
            asked.add(text + " " + limit);
            return List.of(new Scheme(101, "Made-up Fund", "Direct", null, "INF000000AA1"));
        }

        @Override
        public Optional<Scheme> scheme(int schemeCode) {
            throw new AssertionError("not used");
        }

        @Override
        public Optional<NavPoint> latest(int schemeCode) {
            throw new AssertionError("not used");
        }

        @Override
        public List<NavPoint> series(int schemeCode, LocalDate from, LocalDate to) {
            asked.add(schemeCode + " " + from + " " + to);
            return List.of(new NavPoint(from, new BigDecimal("10.5000")),
                    new NavPoint(to, new BigDecimal("1E+3")));
        }

        @Override
        public Optional<NavPoint> allotmentNav(int schemeCode, LocalDate tradeDate, int maxDays) {
            throw new AssertionError("not used");
        }

        @Override
        public boolean historyComplete(int schemeCode, LocalDate date) {
            throw new AssertionError("not used");
        }

        @Override
        public void follow(int schemeCode) {
            throw new AssertionError("not used");
        }
    };

    @Test
    void matchingSchemesAreListed() throws Exception {
        assertThat(search("made", null).getContentAsString()).isEqualTo(
                "[{\"schemeCode\":101,\"name\":\"Made-up Fund\",\"plan\":\"Direct\",\"option\":null,"
                        + "\"isinGrowth\":\"INF000000AA1\"}]");
        search("ab", "1");
        search("a".repeat(100), "50");
        search("  %_  ", null);

        assertThat(asked).containsExactly("made 20", "ab 1", "a".repeat(100) + " 50", "%_ 20");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a", "  a  ", "   ", "a\u0000b"})
    void searchTextMustBeTwoToAHundredPrintableCharacters(String text) throws Exception {
        assertThat(search(text, null).getStatus()).isEqualTo(400);
        assertThat(search("a".repeat(101), null).getStatus()).isEqualTo(400);
        assertThat(call(get(SCHEMES)).getStatus()).isEqualTo(400);
        assertThat(asked).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "51", "-1", "abc"})
    void aSearchLimitOutsideOneToFiftyIsRefused(String limit) throws Exception {
        assertThat(search("made", limit).getStatus()).isEqualTo(400);
        assertThat(asked).isEmpty();
    }

    @Test
    void pricesAreStringsWithoutExponents() throws Exception {
        var response = navs("101", "2026-12-18", "2026-12-22");

        assertThat(response.getContentAsString()).isEqualTo(
                "[{\"date\":\"2026-12-18\",\"nav\":\"10.5000\"},{\"date\":\"2026-12-22\",\"nav\":\"1000\"}]");
        assertThat(asked).containsExactly("101 2026-12-18 2026-12-22");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "", "?from=2026-01-01&to=2026-01-02", "?scheme=1&to=2026-01-02", "?scheme=1&from=2026-01-01",
        "?scheme=x&from=2026-01-01&to=2026-01-02", "?scheme=1&from=01/01/2026&to=2026-01-02",
        "?scheme=1&from=2026-02-30&to=2026-03-01", "?scheme=1&from=2026-01-02&to=2026-01-01",
        "?scheme=1&from=-0001-01-01&to=2026-01-01", "?scheme=1&from=2026-01-01&to=%2B999999999-01-01"
    })
    void aSeriesRequestThatCannotBeAnsweredIsRefused(String query) throws Exception {
        assertThat(call(get(java.net.URI.create(NAVS + query))).getStatus()).isEqualTo(400);
        assertThat(asked).isEmpty();
    }

    @Test
    void aSchemeCodeIsNeverPartOfThePath() throws Exception {
        assertThat(call(get(NAVS + "/101?from=2026-01-01&to=2026-01-02")).getStatus()).isEqualTo(404);
        assertThat(call(get(SCHEMES + "/101")).getStatus()).isEqualTo(404);
    }

    @Test
    void anUnexpectedFailureSaysNothingAboutTheInside() throws Exception {
        broken = true;

        var response = search("made", null);

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "refused", "Exception");
    }

    private MockHttpServletResponse search(String text, String limit) throws Exception {
        var request = get(SCHEMES).queryParam("q", text);
        return call(limit == null ? request : request.queryParam("limit", limit));
    }

    private MockHttpServletResponse navs(String scheme, String from, String to) throws Exception {
        return call(get(NAVS).queryParam("scheme", scheme).queryParam("from", from).queryParam("to", to));
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new NavHistoryController(history))
                .setControllerAdvice(new NavExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
