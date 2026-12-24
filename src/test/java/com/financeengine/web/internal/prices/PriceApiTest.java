package com.financeengine.web.internal.prices;

import static com.financeengine.web.internal.prices.StandInPrices.COMPANY;
import static com.financeengine.web.internal.prices.StandInPrices.FIRST_ISIN;
import static com.financeengine.web.internal.prices.StandInPrices.SECOND_ISIN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.ActionNotAllowedException;
import com.financeengine.marketdata.api.ActionNotFoundException;
import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
import com.financeengine.marketdata.api.InvalidActionException;
import com.financeengine.marketdata.api.NewCorporateAction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The requests against stand-ins for prices and companies. Made-up values. */
@ExtendWith(OutputCaptureExtension.class)
class PriceApiTest {

    private static final String PRICES = "/api/v1/prices";
    private static final String HELD = PRICES + "/held";
    private static final String OF_COMPANY = "/api/v1/companies/" + COMPANY;
    private static final String SERIES = OF_COMPANY + "/prices";
    private static final String ACTIONS = OF_COMPANY + "/actions";
    private static final String UNKNOWN = "/api/v1/companies/" + new UUID(0, 9);
    private static final String SPLIT = """
            {"isin":"XX0000000001","exDate":"2025-01-02","kind":"SPLIT","ratioFrom":"10","ratioTo":"2",
             "newIsin":null,"factor":null,"sourceUrl":"https://example.test/notice"}""";

    private final StandInPrices prices = new StandInPrices();

    @Test
    void anImportSaysWhatBecameOfEachFile() throws Exception {
        var response = call(post(PRICES + "/import"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("{\"files\":["
                + "{\"fileName\":\"a.csv\",\"stored\":2,\"unchanged\":1,\"held\":3,\"rejected\":null},"
                + "{\"fileName\":\"b.csv\",\"stored\":0,\"unchanged\":0,\"held\":0,"
                + "\"rejected\":\"the file is not UTF-8 text\"}]}");
        assertThat(prices.received).containsExactly("import");
    }

    @Test
    void heldRowsShowTheReasonFileAndLine() throws Exception {
        assertThat(call(get(HELD)).getContentAsString()).isEqualTo("[{\"id\":3,\"reason\":\"made-up reason\","
                + "\"fileSha256\":\"abc\",\"fileName\":\"a.csv\",\"lineNumber\":7,\"rawLine\":\"a row\","
                + "\"heldAt\":\"2026-12-23T01:00:00Z\",\"resolution\":null,\"acceptable\":true}]");
        call(get(HELD).param("limit", "1"));
        call(get(HELD).param("limit", "200"));

        assertThat(prices.received).containsExactly(50, 1, 200);
    }

    @ParameterizedTest
    @CsvSource({"held, 0", "held, 201", "held, many", "actions, 0", "actions, 501", "actions, many"})
    void aLimitOutOfRangeIsRefused(String list, String limit) throws Exception {
        String path = list.equals("held") ? HELD : ACTIONS;

        assertProblem(call(get(path).param("limit", limit)), 400);
        assertThat(prices.received).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"accept", "reject"})
    void aDecisionAnswersWithNoContent(String decision) throws Exception {
        var response = call(post(HELD + "/3/" + decision));

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getContentAsString()).isEmpty();
        assertThat(prices.received).containsExactly(decision + " 3");
    }

    @ParameterizedTest
    @ValueSource(strings = {"accept", "reject"})
    void anUnknownRowIsNotFoundAndARefusalSaysWhy(String decision) throws Exception {
        prices.failure = new HeldRowNotFoundException(3);
        assertProblem(call(post(HELD + "/3/" + decision)), 404, "There is no held row 3");

        prices.failure = new HeldRowNotAllowedException("made-up refusal");
        assertProblem(call(post(HELD + "/3/" + decision)), 409, "made-up refusal");
    }

    @Test
    void aSeriesIsAskedForByEveryIsinAndItsDecimalsAreStrings() throws Exception {
        var response = call(get(SERIES).param("from", "2025-01-01").param("to", "2025-12-31"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("{\"points\":["
                + "{\"date\":\"2025-01-01\",\"close\":\"1000\",\"adjustedClose\":null},"
                + "{\"date\":\"2025-01-02\",\"close\":\"345.60\",\"adjustedClose\":\"69.120\"}],"
                + "\"breakDates\":[\"2025-01-02\"],\"suspectDates\":[\"2025-01-03\"]}");
        assertThat(prices.received).containsExactly(List.of(List.of(FIRST_ISIN, SECOND_ISIN),
                LocalDate.of(2025, 1, 1), LocalDate.of(2025, 12, 31)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?from=2025-01-01", "?to=2025-01-01", "?from=2025-01-02&to=2025-01-01",
        "?from=words7391&to=2025-01-01", "?from=2025-02-30&to=2025-03-01", "?from=+12025-01-01&to=2025-01-01",
        "?from=2025-01-01&to=%2B999999-01-01"})
    void aRangeThatIsNotARangeIsRefused(String query) throws Exception {
        var response = call(get(java.net.URI.create(SERIES + query)));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(prices.received).isEmpty();
    }

    @Test
    void anUnknownCompanyIsNotFound() throws Exception {
        String detail = "There is no company " + new UUID(0, 9);

        assertProblem(call(get(UNKNOWN + "/prices").param("from", "2025-01-01").param("to", "2025-01-01")),
                404, detail);
        assertProblem(call(get(UNKNOWN + "/actions")), 404, detail);
        assertProblem(call(json(post(UNKNOWN + "/actions"), SPLIT)), 404, detail);
        assertThat(prices.received).isEmpty();
    }

    @Test
    void actionsAreListedForEveryIsinAndTheLimitKeepsTheNewest() throws Exception {
        prices.actions = List.of(StandInPrices.action(1, LocalDate.of(2024, 1, 2)),
                StandInPrices.action(2, LocalDate.of(2025, 1, 2)));

        assertThat(call(get(ACTIONS)).getContentAsString()).contains("\"id\":1", "\"id\":2");
        assertThat(call(get(ACTIONS).param("limit", "1")).getContentAsString()).isEqualTo(
                "[{\"id\":2,\"isin\":\"XX0000000001\",\"exDate\":\"2025-01-02\",\"kind\":\"SPLIT\","
                        + "\"ratioFrom\":\"10\",\"ratioTo\":\"2\",\"newIsin\":null,\"factor\":null,"
                        + "\"sourceUrl\":\"https://example.test/notice\",\"recordedAt\":\"2026-12-23T01:00:00Z\","
                        + "\"cancelledAt\":null}]");
        assertThat(prices.received).containsOnly(List.of(FIRST_ISIN, SECOND_ISIN));
    }

    @Test
    void addingPassesOnEveryDetail() throws Exception {
        var response = call(json(post(ACTIONS), SPLIT));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).contains("\"id\":7", "\"ratioFrom\":\"10\"");
        assertThat(prices.received).containsExactly(new NewCorporateAction(FIRST_ISIN,
                LocalDate.of(2025, 1, 2), ActionKind.SPLIT, new BigDecimal("10"), new BigDecimal("2"), null,
                null, "https://example.test/notice"));
    }

    @Test
    void whatAKindDoesNotNeedMayBeLeftOut() throws Exception {
        var response = call(json(post(ACTIONS), """
                {"isin":"XX0000000002","exDate":"2025-01-02","kind":"DIVIDEND",
                 "sourceUrl":"https://example.test/notice"}"""));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(prices.received).containsExactly(new NewCorporateAction(SECOND_ISIN,
                LocalDate.of(2025, 1, 2), ActionKind.DIVIDEND, null, null, null, null,
                "https://example.test/notice"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"isin\":\"XX0000000001\"->\"isin\":null",
        "\"isin\":\"XX0000000001\"->\"isin\":7391",
        "\"isin\":\"XX0000000001\"->\"isin\":\"XX0000007391\"",
        "\"exDate\":\"2025-01-02\"->\"exDate\":null",
        "\"exDate\":\"2025-01-02\"->\"exDate\":\"2025-02-30\"",
        "\"exDate\":\"2025-01-02\"->\"exDate\":\"+17391-01-01\"",
        "\"kind\":\"SPLIT\"->\"kind\":\"SHOP7391\"",
        "\"kind\":\"SPLIT\"->\"kind\":null",
        "\"ratioFrom\":\"10\"->\"ratioFrom\":7391",
        "\"ratioTo\":\"2\"->\"ratioTo\":\"7391e3\"",
        "\"factor\":null->\"factor\":\"-7391\"",
        "\"newIsin\":null->\"newIsin\":7391",
        "\"newIsin\":null->\"newIsin\":\"a\\u0000\"",
        "\"sourceUrl\":\"https://example.test/notice\"->\"sourceUrl\":null",
        "\"factor\":null->\"factor\":null,\"extra\":7391"
    })
    void anUnacceptableFieldIsRefusedAndNotRepeated(String change) throws Exception {
        String[] parts = change.split("->");
        String body = SPLIT.replace(parts[0], parts[1]);
        assertThat(body).isNotEqualTo(SPLIT);

        var response = call(json(post(ACTIONS), body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(prices.received).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]", "null", "{}"})
    void aBodyThatIsNotAnActionIsRefused(String body) throws Exception {
        assertProblem(call(json(post(ACTIONS), body)), 400);
        assertThat(prices.received).isEmpty();
    }

    @Test
    void cancellingReturnsTheActionWithoutExponents() throws Exception {
        var response = call(post("/api/v1/actions/5/cancel"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"id\":5", "\"factor\":\"0.00000001\"",
                "\"ratioFrom\":null", "\"cancelledAt\":\"2026-12-23T01:00:00Z\"");
        assertThat(prices.received).containsExactly("cancel 5");
    }

    @Test
    void theRefusalsOfActionsKeepTheirReason() throws Exception {
        prices.failure = new InvalidActionException("made-up invalid");
        assertProblem(call(json(post(ACTIONS), SPLIT)), 400, "made-up invalid");
        prices.failure = new ActionNotAllowedException("made-up refusal");
        assertProblem(call(json(post(ACTIONS), SPLIT)), 409, "made-up refusal");
        prices.failure = new ActionNotFoundException(5);
        assertProblem(call(post("/api/v1/actions/5/cancel")), 404, "No corporate action 5");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/prices/held/id7391/accept", "/api/v1/actions/id7391/cancel"})
    void anIdThatIsNotAnIdIsRefusedAndNotRepeated(String path) throws Exception {
        var response = call(post(path));

        assertThat(response.getStatus()).isEqualTo(400);
        // The problem names the path, which the caller chose; only the detail is checked.
        assertThat(response.getContentAsString()).contains("\"detail\":\"The request could not be read\"");
        assertThat(prices.received).isEmpty();
    }

    @Test
    void anUnexpectedFailureSaysAndLogsNothingAboutTheInside(CapturedOutput output) throws Exception {
        prices.failure = new IllegalStateException("Failing row (7391) at jdbc:postgresql",
                new IllegalArgumentException("row 7391"));

        var response = call(post(PRICES + "/import"));

        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "7391", "Exception");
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

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new PriceController(prices, prices),
                        new CompanyPriceController(prices, prices, prices))
                .setControllerAdvice(new PriceExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
