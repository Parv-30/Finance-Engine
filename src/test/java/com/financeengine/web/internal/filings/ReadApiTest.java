package com.financeengine.web.internal.filings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.InvalidReadException;
import com.financeengine.filings.api.PageNotFoundException;
import com.financeengine.filings.api.ReadConflictException;
import com.financeengine.filings.api.ReadNotFoundException;
import com.financeengine.filings.api.ReadPages;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The reading requests against a stand-in. Made-up values. */
class ReadApiTest {

    private static final UUID ID = StandInFilings.ID;
    private static final String API = "/api/v1";
    private static final String DOCUMENT = API + "/documents/" + ID;
    private static final String READ = API + "/filings/reads/" + ID;
    private static final String START = "{\"periodEnd\":\"2025-03-31\",\"basis\":\"CONSOLIDATED\"}";

    private final StandInReads reads = new StandInReads();

    @Test
    void aReadIsStarted() throws Exception {
        var response = call(start(START));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString())
                .isEqualTo("{\"readId\":\"" + ID + "\",\"runId\":\"" + StandInFilings.OTHER + "\"}");
        assertThat(reads.received).containsExactly(ID, LocalDate.of(2025, 3, 31), Basis.CONSOLIDATED, null);
    }

    @Test
    void theOwnerMayGiveThePages() throws Exception {
        call(start(START.replace("}", ",\"pages\":{\"balanceSheet\":[4,5]}}")));

        assertThat(reads.received.get(3)).isEqualTo(new ReadPages(List.of(4, 5), null));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"periodEnd\":\"2025-03-31\",->",
        "\"2025-03-31\"->\"2025-02-30\"",
        "\"2025-03-31\"->7391",
        "\"CONSOLIDATED\"->\"BOTH7391\"",
        ",\"basis\":\"CONSOLIDATED\"->",
        "}->,\"path7391\":\"x\"}",
        "}->,\"pages\":[7391]}",
        "}->,\"pages\":{\"cash7391\":[1]}}",
        "}->,\"pages\":{\"balanceSheet\":7391}}",
        "}->,\"pages\":{\"balanceSheet\":[\"7391\"]}}",
        "}->,\"pages\":{\"balanceSheet\":[1.5]}}",
        "}->,\"pages\":{\"profitAndLoss\":[null]}}",
        "}->,\"pages\":{\"profitAndLoss\":[739100000000]}}"
    })
    void aStartThatIsNotAcceptableIsRefusedAndNotRepeated(String change) throws Exception {
        String[] parts = change.split("->", -1);
        String body = START.replace(parts[0], parts[1]);
        assertThat(body).isNotEqualTo(START);

        var response = call(start(body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(reads.received).isEmpty();
    }

    @Test
    void theReadsAreListed() throws Exception {
        var response = call(get(API + "/filings/reads"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"id\":\"" + ID + "\"",
                "\"documentId\":\"" + StandInFilings.OTHER + "\"", "\"periodEnd\":\"2025-03-31\"",
                "\"basis\":\"STANDALONE\"", "\"pages\":{\"balanceSheet\":[2],\"profitAndLoss\":[3]}",
                "\"status\":\"HELD\"", "\"problems\":[\"a problem\"]", "\"readerVersion\":\"7\"",
                "\"statementId\":\"" + ID + "\"");
        assertThat(reads.received).containsExactly(50);
    }

    @Test
    void aReadShowsItsLinesAndTheRowsThatMatchedNothing() throws Exception {
        var response = call(get(READ));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"read\":{\"id\":\"" + ID + "\"",
                "\"lines\":[{\"item\":\"EQUITY\",\"section\":\"BALANCE_SHEET\",\"page\":2,\"text\":\"Equity 1,000\","
                        + "\"currentToken\":\"1,000\",\"previousToken\":null,\"value\":\"1000\","
                        + "\"unitScale\":\"10000000\",\"problem\":\"a doubt\"}]",
                "\"unmatched\":[{\"item\":null,\"section\":\"PROFIT_AND_LOSS\",\"page\":3,\"text\":\"Sundry 7\"");
    }

    @Test
    void theSheetIsOnlyEverSaved() throws Exception {
        var response = call(get(READ + "/sheet"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("text/csv;charset=UTF-8");
        assertThat(response.getContentAsString()).isEqualTo(StandInReads.SHEET);
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment")
                .contains("reading-" + ID + ".csv");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    }

    @Test
    void aPageIsSentAsAPicture() throws Exception {
        var response = call(get(DOCUMENT + "/pages/3/image"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("image/png");
        assertThat(response.getContentAsByteArray()).isEqualTo(StandInReads.IMAGE);
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(reads.received).containsExactly(ID, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/filings/reads?limit=0", "/filings/reads?limit=501", "/filings/reads?limit=x7391",
        "/filings/reads/x7391", "/filings/reads/x7391/sheet", "/documents/x7391/pages/1/image",
        "/documents/00000000-0000-0000-0000-000000000001/pages/x7391/image"
    })
    void aValueThatCannotBeReadIsRefused(String path) throws Exception {
        var response = call(get(API + path));

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(reads.received).isEmpty();
    }

    @Test
    void refusalsBecomeProblems() throws Exception {
        reads.failure = new DocumentNotFoundException(ID);
        assertProblem(call(start(START)), 404);
        reads.failure = new ReadNotFoundException(ID);
        assertProblem(call(get(READ)), 404);
        assertProblem(call(get(READ + "/sheet")), 404);
        reads.failure = new PageNotFoundException(9);
        assertProblem(call(get(DOCUMENT + "/pages/9/image")), 404);
        reads.failure = new ReadConflictException("Another read is unfinished");
        assertProblem(call(start(START)), 409);
        reads.failure = new InvalidReadException("The period has not ended");
        assertProblem(call(start(START)), 400);
        reads.failure = new IllegalStateException("secret7391");
        var response = call(get(READ));
        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("7391");
    }

    private static MockHttpServletRequestBuilder start(String body) {
        return post(DOCUMENT + "/reads").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static void assertProblem(MockHttpServletResponse response, int status) {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        return MockMvcBuilders.standaloneSetup(new ReadController(reads))
                .setControllerAdvice(new FilingsExceptionHandler())
                .build()
                .perform(request)
                .andReturn()
                .getResponse();
    }
}
