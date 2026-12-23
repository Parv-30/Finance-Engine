package com.financeengine.web.internal.filings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.financeengine.filings.api.CompanyConflictException;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.CompanyRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidCompanyException;
import com.financeengine.filings.api.ListingStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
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

/** The requests against a stand-in list of companies. Made-up values. */
@ExtendWith(OutputCaptureExtension.class)
class CompanyApiTest {

    private static final String COMPANIES = "/api/v1/companies";
    private static final UUID ID = StandInCompanies.ID;
    private static final String FULL = """
            {"name":"Made Up Bank","industry":"BANK","status":"LISTED","symbol":"MADEUP","note":"a note",
             "isins":[{"isin":"XX0000000001","fromDate":null},{"isin":"XX0000000002","fromDate":"2024-05-01"}]}""";
    private static final String BARE = """
            {"name":"Alpha","industry":"GENERAL","status":"LISTED","symbol":null,"note":null,
             "isins":[{"isin":"XX0000000001","fromDate":null}]}""";

    private final StandInCompanies companies = new StandInCompanies();

    @Test
    void theListWritesOutNulls() throws Exception {
        companies.stored = new CompanyRecord(ID, "Alpha", Industry.GENERAL, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin("XX0000000001", null)));

        var response = call(get(COMPANIES).param("limit", "500"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("[{\"id\":\"" + ID + "\",\"name\":\"Alpha\","
                + "\"industry\":\"GENERAL\",\"status\":\"LISTED\",\"symbol\":null,\"note\":null,"
                + "\"isins\":[{\"isin\":\"XX0000000001\",\"fromDate\":null}]}]");
        assertThat(companies.received).containsExactly(500);
    }

    @Test
    void theLimitIsFiftyUnlessGiven() throws Exception {
        call(get(COMPANIES));

        assertThat(companies.received).containsExactly(50);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "501", "many", "99999999999"})
    void aLimitOutOfRangeIsRefused(String limit) throws Exception {
        assertProblem(call(get(COMPANIES).param("limit", limit)), 400);
        assertThat(companies.received).isEmpty();
    }

    @Test
    void addingPassesOnEveryDetailAndReturnsTheCompany() throws Exception {
        var response = call(json(post(COMPANIES), FULL));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).contains("\"id\":\"" + ID + "\"", "\"symbol\":\"MADEUP\"",
                "\"note\":\"a note\"", "{\"isin\":\"XX0000000002\",\"fromDate\":\"2024-05-01\"}");
        assertThat(companies.received).containsExactly(new CompanyDraft("Made Up Bank", Industry.BANK,
                ListingStatus.LISTED, "MADEUP", "a note",
                List.of(new CompanyIsin("XX0000000001", null),
                        new CompanyIsin("XX0000000002", LocalDate.of(2024, 5, 1)))));
    }

    @Test
    void anOptionalFieldMayBeLeftOutWhenAdding() throws Exception {
        var response = call(json(post(COMPANIES),
                "{\"name\":\"Alpha\",\"industry\":\"GENERAL\",\"status\":\"LISTED\","
                        + "\"isins\":[{\"isin\":\"XX0000000001\"}]}"));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(companies.received).containsExactly(new CompanyDraft("Alpha", Industry.GENERAL,
                ListingStatus.LISTED, null, null, List.of(new CompanyIsin("XX0000000001", null))));
    }

    @Test
    void changingReplacesTheNamedCompany() throws Exception {
        var response = call(json(put(COMPANIES + "/" + ID), BARE));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"name\":\"Alpha\"", "\"symbol\":null");
        assertThat(companies.received).containsExactly(ID, new CompanyDraft("Alpha", Industry.GENERAL,
                ListingStatus.LISTED, null, null, List.of(new CompanyIsin("XX0000000001", null))));
    }

    // A change replaces every detail, so a field left out must not be read as "remove it".
    @ParameterizedTest
    @ValueSource(strings = {"\"symbol\":null,", "\"note\":null,", ",\"fromDate\":null"})
    void aChangeMustSayEveryDetail(String field) throws Exception {
        assertProblem(call(json(put(COMPANIES + "/" + ID), BARE.replace(field, ""))), 400);
        assertThat(companies.received).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "not json", "[]", "null", "{}",
        "{\"id\":\"x\",\"name\":\"Alpha\"}"
    })
    void aBodyThatIsNotACompanyIsRefused(String body) throws Exception {
        assertProblem(call(json(post(COMPANIES), body)), 400);
        assertThat(companies.received).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"name\":\"Alpha\"->\"name\":null",
        "\"name\":\"Alpha\"->\"name\":7391",
        "\"name\":\"Alpha\"->\"name\":\"Al\\u0000pha\"",
        "\"name\":\"Alpha\"->\"name\":\"Alpha\",\"extra\":7391",
        "\"industry\":\"GENERAL\"->\"industry\":\"SHOP7391\"",
        "\"industry\":\"GENERAL\"->\"industry\":0",
        "\"status\":\"LISTED\"->\"status\":null",
        "\"symbol\":null->\"symbol\":7391",
        "\"note\":null->\"note\":[\"7391\"]",
        "\"note\":null->\"note\":\"a\\u0000\"",
        "\"isins\":[->\"isins\":7391,\"was\":[",
        "[{\"isin\":\"XX0000000001\",\"fromDate\":null}]->null",
        "[{\"isin\":\"XX0000000001\",\"fromDate\":null}]->[null]",
        "[{\"isin\":\"XX0000000001\",\"fromDate\":null}]->[\"XX0000007391\"]",
        "\"isin\":\"XX0000000001\"->\"isin\":null",
        "\"isin\":\"XX0000000001\"->\"isin\":7391",
        "\"isin\":\"XX0000000001\"->\"isin\":\"XX0000000001\",\"extra\":7391",
        "\"fromDate\":null->\"fromDate\":\"2024-02-30\"",
        "\"fromDate\":null->\"fromDate\":\"+12024-01-01\"",
        "\"fromDate\":null->\"fromDate\":7391"
    })
    void aValueThatIsNotAcceptableIsRefusedAndNotRepeated(String change) throws Exception {
        String[] parts = change.split("->");
        String body = BARE.replace(parts[0], parts[1]);
        assertThat(body).isNotEqualTo(BARE);

        for (var request : List.of(post(COMPANIES), put(COMPANIES + "/" + ID))) {
            var response = call(json(request, body));

            assertProblem(response, 400);
            assertThat(response.getContentAsString()).doesNotContain("7391");
        }
        assertThat(companies.received).isEmpty();
    }

    @Test
    void thereIsALargestNumberOfIsins() throws Exception {
        assertThat(call(json(post(COMPANIES), withIsins(20))).getStatus()).isEqualTo(201);
        companies.received.clear();

        assertProblem(call(json(post(COMPANIES), withIsins(21))), 400);
        assertThat(companies.received).isEmpty();
    }

    @Test
    void theRefusalsOfTheListKeepTheirReason() throws Exception {
        companies.failure = new InvalidCompanyException("A name is required");
        assertProblem(call(json(post(COMPANIES), BARE)), 400, "A name is required");
        companies.failure = new CompanyNotFoundException(ID);
        assertProblem(call(json(put(COMPANIES + "/" + ID), BARE)), 404, "There is no company " + ID);
        companies.failure = new CompanyConflictException("Another company has the ISIN XX0000000001");
        assertProblem(call(json(post(COMPANIES), BARE)), 409, "Another company has the ISIN XX0000000001");
        assertProblem(call(json(put(COMPANIES + "/" + ID), BARE)), 409,
                "Another company has the ISIN XX0000000001");
    }

    @Test
    void anUnexpectedFailureSaysAndLogsNothingAboutTheInside(CapturedOutput output) throws Exception {
        companies.failure = new IllegalStateException("Failing row (7391) at jdbc:postgresql",
                new IllegalArgumentException("row 7391"));

        var response = call(json(post(COMPANIES), BARE));

        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "7391", "Exception");
        assertThat(output.getAll()).contains("IllegalStateException", "IllegalArgumentException")
                .doesNotContain("7391", "Failing row");
    }

    @Test
    void anIdThatIsNotAnIdIsRefusedAndNotRepeated() throws Exception {
        var response = call(json(put(COMPANIES + "/company7391"), BARE));

        assertProblem(response, 400, "The request could not be read");
        assertThat(companies.received).isEmpty();
    }

    @Test
    void aBodyThatIsNotJsonByTypeIsRefused() throws Exception {
        assertProblem(call(post(COMPANIES).contentType(MediaType.TEXT_PLAIN).content(BARE)), 415);
    }

    @Test
    void thereIsNoWayToDelete() throws Exception {
        assertThat(call(delete(COMPANIES + "/" + ID)).getStatus()).isEqualTo(405);
    }

    private static String withIsins(int count) {
        return BARE.replace("{\"isin\":\"XX0000000001\",\"fromDate\":null}", IntStream.range(0, count)
                .mapToObj(number -> "{\"isin\":\"XX%010d\",\"fromDate\":null}".formatted(number))
                .collect(Collectors.joining(",")));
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
        var mvc = MockMvcBuilders.standaloneSetup(new CompanyController(companies))
                .setControllerAdvice(new CompanyExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
