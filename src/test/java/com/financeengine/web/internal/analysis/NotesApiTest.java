package com.financeengine.web.internal.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.InvalidNotesException;
import com.financeengine.filings.api.NotesChangedException;
import com.financeengine.filings.api.NotesRefusedException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The risk note requests against a stand-in. Made-up values. */
class NotesApiTest {

    private static final String NOTES =
            "/api/v1/documents/" + StandInReportNotes.DOCUMENT + "/notes";
    private static final String PREVIEW = NOTES + "/preview";
    private static final String COMPANY_NOTES =
            "/api/v1/companies/" + StandInReportNotes.COMPANY + "/notes";
    private static final String HASH = "\"contentHash\":\"" + StandInReportNotes.HASH + "\"";
    private static final String CONFIRM = "{\"pages\":[3,4]," + HASH + "}";

    private final StandInReportNotes notes = new StandInReportNotes();

    @Test
    void thePreviewIsAllThatIsKnownOfWhatWouldBeSent() throws Exception {
        var response = call(get(PREVIEW).queryParam("pages", "3,4"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("{\"documentId\":\""
                + StandInReportNotes.DOCUMENT + "\",\"pages\":[3,4],"
                + "\"instructions\":\"Quote the risks.\",\"text\":\"=== page 3 ===\\nA made-up risk.\\n\"," + HASH
                + ",\"siteVerdict\":\"UNCLEAR\",\"termsNote\":\"Made-up terms.\"}");
        assertThat(notes.received).containsExactly(StandInReportNotes.DOCUMENT, List.of(3, 4));
    }

    @Test
    void theConfirmedPagesAndHashStartARun() throws Exception {
        var response = call(json(CONFIRM));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString())
                .isEqualTo("{\"runId\":\"" + StandInReportNotes.RUN + "\"}");
        assertThat(notes.received).containsExactly(StandInReportNotes.DOCUMENT, List.of(3, 4),
                StandInReportNotes.HASH);
    }

    @Test
    void theNotesOfACompanyNameTheirDocumentAndPage() throws Exception {
        assertThat(call(get(COMPANY_NOTES)).getContentAsString()).isEqualTo("[{\"id\":\""
                + StandInReportNotes.NOTE + "\",\"documentId\":\"" + StandInReportNotes.DOCUMENT
                + "\",\"topic\":\"Debt\",\"quote\":\"The made-up debt may rise.\",\"page\":3,"
                + "\"summary\":\"Debt may rise.\",\"model\":\"made-up-model\","
                + "\"promptVersion\":\"1\",\"createdAt\":\"2026-06-30T10:15:30Z\",\"dropped\":2}]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]", "null", "{}",
            "{\"pages\":[3]}",
            "{\"contentHash\":\"cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd\"}",
            "{\"pages\":[3],\"contentHash\":\"7391\"}",
            "{\"pages\":[\"7391\"],\"contentHash\":\"cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd\"}",
            "{\"pages\":[3.7391],\"contentHash\":\"cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd\"}",
            "{\"pages\":7391,\"contentHash\":\"cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd\"}",
            "{\"pages\":[3],\"contentHash\":\"cdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcdcd\",\"x\":7391}"})
    void aBodyThatIsNotAConfirmationIsRefusedAndNotRepeated(String body) throws Exception {
        var response = call(json(body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(notes.received).isEmpty();
    }

    @Test
    void pagesThatAreNotNumbersAreRefusedAndNotRepeated() throws Exception {
        var response = call(get(PREVIEW).queryParam("pages", "x7391"));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertProblem(call(get(PREVIEW)), 400);
        assertThat(notes.received).isEmpty();
    }

    @Test
    void unacceptablePagesAreABadRequestWithTheirReason() throws Exception {
        notes.failure = new InvalidNotesException("Pick the pages");

        assertProblem(call(get(PREVIEW).queryParam("pages", "")), 400, "Pick the pages");
        assertProblem(call(json(CONFIRM)), 400, "Pick the pages");
    }

    @Test
    void aChangedTextAndARefusalAreConflictsWithTheirReason() throws Exception {
        notes.failure = new NotesChangedException();
        assertProblem(call(json(CONFIRM)), 409, "The text changed since it was previewed");

        notes.failure = new NotesRefusedException("Page 3 has no text");
        assertProblem(call(json(CONFIRM)), 409, "Page 3 has no text");
        assertProblem(call(get(PREVIEW).queryParam("pages", "3")), 409, "Page 3 has no text");
    }

    @Test
    void anUnknownDocumentOrCompanyIsNotFound() throws Exception {
        notes.failure = new DocumentNotFoundException(StandInReportNotes.DOCUMENT);
        assertProblem(call(json(CONFIRM)), 404,
                "There is no document " + StandInReportNotes.DOCUMENT);

        notes.failure = new CompanyNotFoundException(StandInReportNotes.COMPANY);
        assertProblem(call(get(COMPANY_NOTES)), 404,
                "There is no company " + StandInReportNotes.COMPANY);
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

    private static MockHttpServletRequestBuilder json(String body) {
        return post(NOTES).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new NotesController(notes))
                .setControllerAdvice(new AnalysisExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
