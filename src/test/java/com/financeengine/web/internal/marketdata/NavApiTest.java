package com.financeengine.web.internal.marketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.financeengine.marketdata.api.HeldNav;
import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.api.HeldRow;
import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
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
            throw new UnsupportedOperationException("The held rows come from the review");
        }
    };

    private final List<String> decisions = new ArrayList<>();
    private RuntimeException refusal;

    private final HeldReview review = new HeldReview() {
        @Override
        public List<HeldRow> rows(int limit) {
            limits.add(limit);
            return List.of(new HeldRow(3, "made-up reason", "abc", 7, "a row",
                    Instant.parse("2026-12-23T01:00:00Z"), null, true));
        }

        @Override
        public void accept(long id) {
            decide("accept " + id);
        }

        @Override
        public void reject(long id) {
            decide("reject " + id);
        }

        private void decide(String decision) {
            if (refusal != null) {
                throw refusal;
            }
            decisions.add(decision);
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
                "[{\"id\":3,\"reason\":\"made-up reason\",\"fileSha256\":\"abc\",\"lineNumber\":7,\"rawLine\":\"a row\","
                        + "\"heldAt\":\"2026-12-23T01:00:00Z\",\"resolution\":null,\"acceptable\":true}]");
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

    @ParameterizedTest
    @ValueSource(strings = {"accept", "reject"})
    void aDecisionAnswersWithNoContent(String decision) throws Exception {
        var response = post(HELD + "/3/" + decision);

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getContentAsString()).isEmpty();
        assertThat(decisions).containsExactly(decision + " 3");
    }

    @ParameterizedTest
    @ValueSource(strings = {"accept", "reject"})
    void anUnknownRowIsNotFoundAndARefusalSaysWhy(String decision) throws Exception {
        refusal = new HeldRowNotFoundException(3);
        assertThat(post(HELD + "/3/" + decision).getStatus()).isEqualTo(404);

        refusal = new HeldRowNotAllowedException("made-up refusal");
        var response = post(HELD + "/3/" + decision);

        assertThat(response.getStatus()).isEqualTo(409);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getContentAsString()).contains("made-up refusal").doesNotContain("Exception");
    }

    @Test
    void anIdThatIsNotANumberIsRefused() throws Exception {
        assertThat(post(HELD + "/abc/accept").getStatus()).isEqualTo(400);
        assertThat(decisions).isEmpty();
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
        return mvc().perform(get(path)).andReturn().getResponse();
    }

    private MockHttpServletResponse post(String path) throws Exception {
        return mvc().perform(MockMvcRequestBuilders.post(path)).andReturn().getResponse();
    }

    private MockMvc mvc() {
        return MockMvcBuilders.standaloneSetup(new NavController(status, review))
                .setControllerAdvice(new NavExceptionHandler())
                .build();
    }
}
