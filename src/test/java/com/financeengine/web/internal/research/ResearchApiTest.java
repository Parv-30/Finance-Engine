package com.financeengine.web.internal.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.filings.api.Industry;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.InvalidScreenException;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.ScreeningUnavailableException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The score, screen and shortlist requests against a stand-in. Made-up values. */
@ExtendWith(OutputCaptureExtension.class)
class ResearchApiTest {

    private static final String RESEARCH = "/api/v1/research";
    private static final String ID = StandInResearch.ID.toString();
    private static final String SCORE = "/api/v1/companies/" + ID + "/score";
    private static final LocalDate AS_OF = LocalDate.of(2026, 6, 30);
    private static final String RULES = """
            {"industries":["BANK","GENERAL"],"minimumScores":{"QUALITY":"50.5"},\
            "excludedWarnings":["LOSS"],"excludeStale":true}""";
    private static final ScreenRules READ_RULES = new ScreenRules(
            Set.of(Industry.GENERAL, Industry.BANK),
            Map.of(Component.QUALITY, new BigDecimal("50.5")), Set.of(CompanyWarning.LOSS), true);
    private static final String RULE_SET = "{\"name\":\"Steady\",\"rules\":" + RULES + "}";
    private static final String SCREEN = "{\"asOf\":\"2026-06-30\",\"rules\":" + RULES + "}";
    private static final String SHORTLIST =
            "{\"name\":\"June\",\"asOf\":\"2026-06-30\",\"rules\":" + RULES + "}";
    private static final String SCORE_JSON = "{\"industry\":\"GENERAL\",\"basis\":\"CONSOLIDATED\","
            + "\"periodEnd\":\"2026-03-31\",\"statementIds\":[\"" + ID + "\"],"
            + "\"price\":{\"date\":\"2026-06-29\",\"close\":\"345.60\"},"
            + "\"metrics\":[{\"metric\":\"ROE\",\"value\":\"20\",\"score\":\"75.00\"},"
            + "{\"metric\":\"ROCE\",\"value\":null,\"score\":null}],"
            + "\"components\":{\"QUALITY\":null,\"GROWTH\":\"65.00\",\"RISK\":null,"
            + "\"VALUATION\":null},\"overall\":null,\"knownMetrics\":1,\"totalMetrics\":2,"
            + "\"warnings\":[\"LOSS\"],\"staleFigures\":false,\"stalePrice\":true,\"capitalNotIncluded\":true,"
            + "\"badLoansCompanyAlone\":true,"
            + "\"badLoansStatementId\":\"" + StandInResearch.ID + "\"}";

    private final StandInResearch research = new StandInResearch();

    @Test
    void aScoreIsSentWithDecimalsAsStringsAndUnknownsAsNull() throws Exception {
        var response = call(get(SCORE).param("asOf", "2026-06-30"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(SCORE_JSON);
        assertThat(research.received).containsExactly(StandInResearch.ID, AS_OF);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?asOf=", "?asOf=june7391", "?asOf=2026-02-30",
            "?asOf=%2B12026-01-01", "?asOf=-0001-01-01"})
    void aScoreNeedsAUsableDate(String query) throws Exception {
        var response = call(get(SCORE + query));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(research.received).isEmpty();
    }

    @Test
    void anUnknownCompanyOrShortlistIsNotFound() throws Exception {
        research.missing = true;

        assertProblem(call(get(SCORE).param("asOf", "2026-06-30")), 404,
                "There is no company " + ID);
        assertProblem(call(get(RESEARCH + "/shortlists/" + ID)), 404,
                "There is no shortlist " + ID);
    }

    @Test
    void aRuleSetIsAddedAndSentBack() throws Exception {
        var response = call(json(RESEARCH + "/rule-sets", RULE_SET));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).isEqualTo("{\"id\":\"" + ID
                + "\",\"name\":\"Steady\",\"rules\":{\"industries\":[\"GENERAL\",\"BANK\"],"
                + "\"minimumScores\":{\"QUALITY\":\"50.5\"},\"excludedWarnings\":[\"LOSS\"],"
                + "\"excludeStale\":true},\"createdAt\":\"2026-06-30T10:15:30Z\"}");
        assertThat(research.received).containsExactly("Steady", READ_RULES);
    }

    @Test
    void aScreenSendsTheThreeLists() throws Exception {
        var response = call(json(RESEARCH + "/screen", SCREEN));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString())
                .startsWith("{\"asOf\":\"2026-06-30\",\"scorecardVersion\":\"v1\",\"rules\":{")
                .contains("\"passed\":[{\"companyId\":\"" + ID + "\",\"companyName\":\"Alpha\","
                        + "\"reasons\":[],\"score\":" + SCORE_JSON + "}],\"failed\":[")
                .contains("\"reasons\":[{\"kind\":\"EXCLUDED_WARNING\",\"component\":null,"
                        + "\"warning\":\"LOSS\"}]")
                .contains("\"notJudged\":[", "\"reasons\":[{\"kind\":\"SCORE_UNKNOWN\","
                        + "\"component\":\"RISK\",\"warning\":null}]", "\"price\":null",
                        "\"basis\":null", "\"periodEnd\":null");
        assertThat(research.received).containsExactly(READ_RULES, AS_OF);
    }

    @Test
    void aShortlistIsSaved() throws Exception {
        var response = call(json(RESEARCH + "/shortlists", SHORTLIST));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).startsWith("{\"id\":\"" + ID
                + "\",\"name\":\"June\",\"createdAt\":\"2026-06-30T10:15:30Z\",\"result\":{"
                + "\"asOf\":\"2026-06-30\"");
        assertThat(research.received).containsExactly("June", READ_RULES, AS_OF);
    }

    @Test
    void savedThingsAreListedAndRead() throws Exception {
        assertThat(call(get(RESEARCH + "/shortlists")).getContentAsString()).isEqualTo(
                "[{\"id\":\"" + ID + "\",\"name\":\"June\",\"asOf\":\"2026-06-30\","
                        + "\"scorecardVersion\":\"v1\",\"createdAt\":\"2026-06-30T10:15:30Z\"}]");
        assertThat(call(get(RESEARCH + "/rule-sets").param("limit", "100")).getContentAsString())
                .startsWith("[{\"id\":\"" + ID + "\",\"name\":\"Steady\",\"rules\":{");
        assertThat(call(get(RESEARCH + "/shortlists/" + ID)).getContentAsString())
                .startsWith("{\"id\":\"" + ID + "\",\"name\":\"June\"")
                .contains("\"result\":{\"asOf\":\"2026-06-30\"");
        assertThat(research.received).containsExactly(20, 100, StandInResearch.ID);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "101", "many7391"})
    void aLimitOutOfRangeIsRefused(String limit) throws Exception {
        for (String list : List.of("/rule-sets", "/shortlists")) {
            var response = call(get(RESEARCH + list).param("limit", limit));

            assertProblem(response, 400);
            assertThat(response.getContentAsString()).doesNotContain("7391");
        }
        assertThat(research.received).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "not json", "[]", "null", "{}",
    })
    void aBodyThatIsNotTheRequestIsRefused(String body) throws Exception {
        for (String path : List.of("/rule-sets", "/screen", "/shortlists")) {
            assertProblem(call(json(RESEARCH + path, body)), 400);
        }
        assertThat(research.received).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"name\":\"June\"->\"name\":null",
        "\"name\":\"June\"->\"name\":7391",
        "\"name\":\"June\"->\"name\":\"Ju\\u0000ne\"",
        "\"name\":\"June\"->\"name\":\"June\",\"extra\":7391",
        "\"asOf\":\"2026-06-30\"->\"asOf\":null",
        "\"asOf\":\"2026-06-30\"->\"asOf\":\"2026-02-30\"",
        "\"asOf\":\"2026-06-30\"->\"asOf\":\"+12026-01-01\"",
        "\"asOf\":\"2026-06-30\"->\"asOf\":7391",
        "\"rules\":{->\"rules\":7391,\"was\":{",
        "\"industries\":[\"BANK\",\"GENERAL\"],->",
        "\"industries\":[\"BANK\",\"GENERAL\"]->\"industries\":\"BANK7391\"",
        "\"industries\":[\"BANK\",\"GENERAL\"]->\"industries\":[\"SHOP7391\"]",
        "\"industries\":[\"BANK\",\"GENERAL\"]->\"industries\":[null]",
        "{\"QUALITY\":\"50.5\"}->[]",
        "\"QUALITY\"->\"LUCK7391\"",
        "\"50.5\"->50",
        "\"50.5\"->null",
        "\"50.5\"->\"7391e3\"",
        "\"excludedWarnings\":[\"LOSS\"]->\"excludedWarnings\":[0]",
        "\"excludeStale\":true->\"excludeStale\":\"true\"",
        "\"excludeStale\":true->\"excludeStale\":true,\"extra\":7391"
    })
    void aValueThatIsNotAcceptableIsRefusedAndNotRepeated(String change) throws Exception {
        String[] parts = change.split("->", -1);
        String body = SHORTLIST.replace(parts[0], parts[1]);
        assertThat(body).isNotEqualTo(SHORTLIST);

        var response = call(json(RESEARCH + "/shortlists", body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(research.received).isEmpty();
    }

    @Test
    void aMinimumScoreOutOfRangeIsRefusedByTheRules() throws Exception {
        assertProblem(call(json(RESEARCH + "/screen", SCREEN.replace("50.5", "101"))), 400,
                "A minimum score is from 0 to 100");
        assertThat(research.received).isEmpty();
    }

    @Test
    void theRefusalsOfResearchKeepTheirReason() throws Exception {
        List<MockHttpServletRequestBuilder> needFigures = List.of(
                get(SCORE).param("asOf", "2026-06-30"), json(RESEARCH + "/screen", SCREEN),
                json(RESEARCH + "/shortlists", SHORTLIST));
        research.failure = new ScreeningUnavailableException();
        for (var request : needFigures) {
            assertProblem(call(request), 409, "Company figures and prices are not stored yet");
        }
        research.failure = new InvalidScreenException("A name has 1 to 200 characters");
        assertProblem(call(json(RESEARCH + "/rule-sets", RULE_SET)), 400,
                "A name has 1 to 200 characters");
    }

    @Test
    void anUnexpectedFailureSaysAndLogsNothingAboutTheInside(CapturedOutput output)
            throws Exception {
        research.failure = new IllegalStateException("Failing row (7391) at jdbc:postgresql",
                new IllegalArgumentException("row 7391"));

        for (var request : List.of(get(SCORE).param("asOf", "2026-06-30"),
                json(RESEARCH + "/screen", SCREEN))) {
            var response = call(request);

            assertProblem(response, 500);
            assertThat(response.getContentAsString()).doesNotContain("jdbc", "7391", "Exception");
        }
        assertThat(output.getAll()).contains("IllegalStateException", "IllegalArgumentException")
                .doesNotContain("7391", "Failing row");
    }

    private static void assertProblem(MockHttpServletResponse response, int status) {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    }

    private static void assertProblem(MockHttpServletResponse response, int status, String detail)
            throws Exception {
        assertProblem(response, status);
        assertThat(response.getContentAsString()).contains("\"detail\":\"" + detail + "\"");
    }

    private static MockHttpServletRequestBuilder json(String path, String body) {
        return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var mvc = MockMvcBuilders
                .standaloneSetup(new CompanyScoreController(research),
                        new ShortlistController(research))
                .setControllerAdvice(new ResearchExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
