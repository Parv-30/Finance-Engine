package com.financeengine.web.internal.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.financeengine.marketdata.api.HeldNav;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class NavApiTest {

    private static final String SUMMARY = "/api/v1/marketdata/navs/summary";
    private static final String HELD = "/api/v1/marketdata/navs/held";

    private final List<Integer> limits = new ArrayList<>();
    private boolean broken;

    private final NavStatus status = new NavStatus() {
        @Override
        public NavSummary summary() {
            if (broken) {
                throw new IllegalStateException("jdbc connection refused");
            }
            return new NavSummary(Optional.of(LocalDate.of(2026, 12, 23)), Optional.empty(), 4, 6, 1);
        }

        @Override
        public List<HeldNav> held(int limit) {
            limits.add(limit);
            return List.of(new HeldNav("made-up reason", "abc", 7, "a row", Instant.parse("2026-12-23T01:00:00Z")));
        }
    };

    @Test
    void theSummaryHasTheFieldsOfTheRfc() throws Exception {
        assertThat(call(SUMMARY).getContentAsString()).isEqualTo(
                "{\"coveredThrough\":\"2026-12-23\",\"latestNavDate\":null,\"schemes\":4,\"navRows\":6,"
                        + "\"heldRows\":1}");
    }

    @Test
    void heldRowsShowTheReasonFileAndLine() throws Exception {
        assertThat(call(HELD).getContentAsString()).isEqualTo(
                "[{\"reason\":\"made-up reason\",\"fileSha256\":\"abc\",\"lineNumber\":7,\"rawLine\":\"a row\","
                        + "\"heldAt\":\"2026-12-23T01:00:00Z\"}]");
        call(HELD + "?limit=1");
        call(HELD + "?limit=200");

        assertThat(limits).containsExactly(50, 1, 200);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "201", "-1", "abc"})
    void aLimitOutsideOneToTwoHundredIsRefused(String limit) throws Exception {
        assertThat(call(HELD + "?limit=" + limit).getStatus()).isEqualTo(400);
        assertThat(limits).isEmpty();
    }

    @Test
    void anUnexpectedFailureSaysNothingAboutTheInside() throws Exception {
        broken = true;

        var response = call(SUMMARY);

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "refused", "Exception");
    }

    private MockHttpServletResponse call(String path) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new NavController(status))
                .setControllerAdvice(new NavExceptionHandler())
                .build();
        return mvc.perform(get(path)).andReturn().getResponse();
    }
}
