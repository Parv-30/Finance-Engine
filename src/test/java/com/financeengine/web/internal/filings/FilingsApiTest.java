package com.financeengine.web.internal.filings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.InvalidDocumentException;
import com.financeengine.filings.api.InvalidSiteException;
import com.financeengine.filings.api.InvalidStatementException;
import com.financeengine.filings.api.SiteDraft;
import com.financeengine.filings.api.SiteNotPermittedException;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.api.StatementConflictException;
import com.financeengine.filings.api.StatementNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The site, document and statement requests against a stand-in. Made-up values. */
@ExtendWith(OutputCaptureExtension.class)
class FilingsApiTest {

    private static final UUID ID = StandInFilings.ID;
    private static final String API = "/api/v1";
    private static final String SITE = API + "/companies/" + ID + "/site";
    private static final String DOCUMENT = API + "/documents/" + ID;
    private static final String STATEMENT = API + "/statements/" + ID;
    private static final String FULL_SITE = """
            {"listingUrl":"https://example.test/investors","documentHosts":["files.example.test"],
             "termsUrl":"https://example.test/terms","termsReadOn":"2025-01-02","termsNote":"clause 4",
             "verdict":"UNCLEAR","riskAcceptedOn":"2025-01-03","reactivate":true}""";
    private static final String UPDATE = "{\"kind\":\"ANNUAL_REPORT\",\"publishedOn\":\"2025-05-01\"}";

    private final StandInFilings filings = new StandInFilings();

    @Test
    void theSiteEntryIsShown() throws Exception {
        var response = call(get(SITE));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"companyId\":\"" + ID + "\"",
                "\"documentHosts\":[\"files.example.test\"]", "\"verdict\":null", "\"state\":\"ACTIVE\"",
                "\"blockedReason\":null");
    }

    @Test
    void aCompanyWithoutASiteEntryHasNone() throws Exception {
        filings.noSite = true;

        assertProblem(call(get(SITE)), 404, "The company has no site entry");
    }

    @Test
    void theSiteEntryIsReplaced() throws Exception {
        var response = call(json(put(SITE), FULL_SITE));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(filings.received).containsExactly(ID, new SiteDraft("https://example.test/investors",
                List.of("files.example.test"), "https://example.test/terms", LocalDate.of(2025, 1, 2), "clause 4",
                SiteVerdict.UNCLEAR, LocalDate.of(2025, 1, 3), true));
    }

    @Test
    void aSiteEntryIsNotReactivatedUnlessAsked() throws Exception {
        call(json(put(SITE), FULL_SITE.replace(",\"reactivate\":true", "")));

        assertThat(((SiteDraft) filings.received.get(1)).reactivate()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "\"listingUrl\":\"https://example.test/investors\"->\"listingUrl\":null",
        "\"listingUrl\":\"https://example.test/investors\"->\"listingUrl\":7391",
        "[\"files.example.test\"]->null",
        "[\"files.example.test\"]->\"7391\"",
        "[\"files.example.test\"]->[7391]",
        "[\"files.example.test\"]->[null]",
        "\"termsNote\":\"clause 4\",->",
        "\"verdict\":\"UNCLEAR\"->\"verdict\":\"YES7391\"",
        "\"termsReadOn\":\"2025-01-02\"->\"termsReadOn\":\"2025-02-30\"",
        "\"reactivate\":true->\"reactivate\":\"7391\"",
        "\"reactivate\":true->\"reactivate\":true,\"state7391\":\"ACTIVE\""
    })
    void aSiteEntryThatIsNotAcceptableIsRefusedAndNotRepeated(String change) throws Exception {
        String[] parts = change.split("->", -1);
        String body = FULL_SITE.replace(parts[0], parts[1]);
        assertThat(body).isNotEqualTo(FULL_SITE);

        var response = call(json(put(SITE), body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(filings.received).isEmpty();
    }

    @Test
    void collectingStartsARun() throws Exception {
        var response = call(post(SITE + "/collect"));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString()).isEqualTo("{\"runId\":\"" + StandInFilings.OTHER + "\"}");
        assertThat(filings.received).containsExactly(ID);
    }

    @Test
    void documentsAreListedWithTheirHash() throws Exception {
        var response = call(get(API + "/companies/" + ID + "/documents"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"sha256\":\"" + StandInFilings.SHA + "\"",
                "\"originalName\":\"report.pdf\"", "\"firstSeenAt\":\"2025-05-02T03:04:05Z\"", "\"url\":null");
        assertThat(filings.received).containsExactly(ID, 50);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/companies/00000000-0000-0000-0000-000000000001/documents",
        "/companies/00000000-0000-0000-0000-000000000001/statements", "/statements/held"})
    void everyListHasALimit(String path) throws Exception {
        assertThat(call(get(API + path).param("limit", "500")).getStatus()).isEqualTo(200);
        assertThat(filings.received).contains(500);
        filings.received.clear();

        for (String limit : List.of("0", "501", "many")) {
            assertProblem(call(get(API + path).param("limit", limit)), 400);
        }
        assertThat(filings.received).isEmpty();
    }

    @Test
    void aDocumentIsUpdated() throws Exception {
        assertThat(call(json(put(DOCUMENT), UPDATE)).getStatus()).isEqualTo(200);
        assertThat(filings.received).containsExactly(ID,
                new DocumentUpdate(DocumentKind.ANNUAL_REPORT, LocalDate.of(2025, 5, 1), null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "{\"kind\":\"OTHER\"}", "{\"publishedOn\":null}",
        "{\"kind\":\"BOOK7391\",\"publishedOn\":null}", "{\"kind\":\"OTHER\",\"publishedOn\":7391}",
        "{\"kind\":\"OTHER\",\"publishedOn\":null,\"url\":7391}",
        "{\"kind\":\"OTHER\",\"publishedOn\":null,\"sha7391\":null}"})
    void anUpdateThatIsNotAcceptableIsRefused(String body) throws Exception {
        var response = call(json(put(DOCUMENT), body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(filings.received).isEmpty();
    }

    @Test
    void aFileIsSentAsAnAttachmentThatIsNotSniffed(@TempDir Path directory) throws IOException, Exception {
        filings.file = Files.writeString(directory.resolve("stored"), "<html>made up</html>");
        filings.name = "a \"b\".html";

        var response = call(get(DOCUMENT + "/content"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("application/octet-stream");
        assertThat(response.getHeader("Content-Disposition")).startsWith("attachment;").contains("filename");
        assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(response.getContentAsString()).isEqualTo("<html>made up</html>");
    }

    @Test
    void theInboxAndTheSheetsReportCountsAndReasons() throws Exception {
        assertThat(call(post(API + "/filings/inbox-scan")).getContentAsString()).isEqualTo(
                "{\"added\":2,\"alreadyStored\":1,"
                        + "\"refused\":[{\"file\":\"x.txt\",\"reason\":\"No company has this ISIN\"}]}");
        assertThat(call(post(API + "/filings/sheets-import")).getContentAsString()).isEqualTo(
                "{\"added\":3,\"unchanged\":2,\"held\":1,"
                        + "\"rejected\":[{\"file\":\"s.csv\",\"problems\":[\"line 1: not the sheet header\"]}]}");
    }

    @Test
    void statementsCarryDecimalsAsPlainStringsAndTheirSource() throws Exception {
        String expected = "\"unitScale\":\"10000000\"";
        String figure = "{\"item\":\"REVENUE\",\"value\":\"1000\",\"page\":4,\"tag\":null,\"context\":null}";

        for (var request : List.of(get(API + "/companies/" + ID + "/statements"), get(API + "/statements/held"),
                post(DOCUMENT + "/read-xbrl"))) {
            var response = call(request);

            assertThat(response.getStatus()).isEqualTo(200);
            assertThat(response.getContentAsString()).contains(expected, figure, "\"audited\":null",
                    "\"documentId\":\"" + StandInFilings.OTHER + "\"", "\"holdReasons\":[\"a reason\"]");
        }
    }

    @Test
    void aStatementSaysWhoAcceptedItAndOnWhat() throws Exception {
        assertThat(call(get(API + "/companies/" + ID + "/statements")).getContentAsString())
                .contains("\"acceptedBy\":\"CHECKS\"", "\"evidence\":[\"some evidence\"]");
        assertThat(call(get(API + "/statements/held")).getContentAsString())
                .contains("\"acceptedBy\":null", "\"evidence\":[]");
    }

    @Test
    void aHeldStatementIsAcceptedWithANoteOrRejectedWithOrWithoutOne() throws Exception {
        assertThat(call(json(post(STATEMENT + "/accept"), "{\"note\":\"checked\"}")).getContentAsString())
                .contains("\"status\":\"ACCEPTED\"");
        assertThat(call(post(STATEMENT + "/reject")).getContentAsString()).contains("\"status\":\"REJECTED\"");
        assertThat(call(json(post(STATEMENT + "/reject"), "{\"note\":\"wrong\"}")).getStatus()).isEqualTo(200);
        assertThat(filings.received).containsExactly(ID, "checked", ID, null, ID, "wrong");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"accept|{}", "accept|{\"note\":null}", "accept|{\"note\":7391}",
        "accept|{\"note\":\"a\",\"x7391\":1}", "reject|{\"note\":7391}", "reject|[]",
        "reject|{\"note\":\"a\\u0000\"}"})
    void aDecisionThatIsNotAcceptableIsRefused(String decision, String body) throws Exception {
        var response = call(json(post(STATEMENT + "/" + decision), body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(filings.received).isEmpty();
    }

    @Test
    void theRefusalsOfFilingsKeepTheirReason() throws Exception {
        filings.failure = new InvalidSiteException("A document host is a plain host name");
        assertProblem(call(json(put(SITE), FULL_SITE)), 400, "A document host is a plain host name");
        filings.failure = new InvalidDocumentException("The publication date is in the future");
        assertProblem(call(json(put(DOCUMENT), UPDATE)), 400, "The publication date is in the future");
        filings.failure = new InvalidStatementException("the file has no annual period");
        assertProblem(call(post(DOCUMENT + "/read-xbrl")), 400, "the file has no annual period");
        filings.failure = new CompanyNotFoundException(ID);
        assertProblem(call(get(SITE)), 404, "There is no company " + ID);
        filings.failure = new DocumentNotFoundException(ID);
        assertProblem(call(get(DOCUMENT + "/content")), 404, "There is no document " + ID);
        filings.failure = new StatementNotFoundException(ID);
        assertProblem(call(post(STATEMENT + "/reject")), 404, "No statement " + ID);
        filings.failure = new SiteNotPermittedException("The company has no site entry");
        assertProblem(call(post(SITE + "/collect")), 409, "The company has no site entry");
        filings.failure = new DocumentConflictException("The document is not stored yet");
        assertProblem(call(get(DOCUMENT + "/content")), 409, "The document is not stored yet");
        filings.failure = new StatementConflictException("Only a held statement can be accepted or rejected");
        assertProblem(call(post(STATEMENT + "/reject")), 409,
                "Only a held statement can be accepted or rejected");
    }

    @Test
    void anUnexpectedFailureSaysAndLogsNothingAboutTheInside(CapturedOutput output) throws Exception {
        filings.failure = new IllegalStateException("Failing row (7391)");

        var response = call(post(API + "/filings/sheets-import"));

        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("7391", "Exception");
        assertThat(output.getAll()).contains("IllegalStateException").doesNotContain("Failing row");
    }

    @Test
    void anIdThatIsNotAnIdIsRefusedAndNotRepeated() throws Exception {
        assertProblem(call(get(API + "/documents/x7391/content")), 400, "The request could not be read");
        assertThat(filings.received).isEmpty();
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
        var mvc = MockMvcBuilders.standaloneSetup(new SiteController(filings), new DocumentController(filings),
                        new StatementController(filings))
                .setControllerAdvice(new FilingsExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
