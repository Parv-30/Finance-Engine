package com.financeengine.web.internal.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.financeengine.research.api.AnalysisState;
import com.financeengine.research.api.ExplanationChangedException;
import com.financeengine.research.api.ExplanationUnavailableException;
import com.financeengine.research.api.ScreeningUnavailableException;
import java.time.Instant;
import java.util.List;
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

/** The analysis state and explanation requests against a stand-in. Made-up values. */
@ExtendWith(OutputCaptureExtension.class)
class AnalysisApiTest {

    private static final String STATE = "/api/v1/analysis/state";
    private static final String ID = StandInExplanations.ID.toString();
    private static final String EXPLANATION = "/api/v1/companies/" + ID + "/explanation";
    private static final String PREVIEW = EXPLANATION + "/preview";
    private static final String CONFIRM = "{\"contentHash\":\"" + StandInExplanations.HASH + "\"}";

    private final StandInExplanations explanations = new StandInExplanations();

    @Test
    void theStateOfTheModelIsSent() throws Exception {
        assertThat(call(get(STATE)).getContentAsString()).isEqualTo("{\"configured\":true,"
                + "\"model\":\"made-up-model\",\"callsToday\":3,\"dailyLimit\":100,"
                + "\"pausedUntil\":null}");

        explanations.state = new AnalysisState(false, null, 0, 100,
                Instant.parse("2026-06-30T10:30:00Z"));

        assertThat(call(get(STATE)).getContentAsString())
                .contains("\"configured\":false,\"model\":null",
                        "\"pausedUntil\":\"2026-06-30T10:30:00Z\"");
    }

    @Test
    void thePreviewIsAllThatWouldBeSentAndItsHash() throws Exception {
        var response = call(get(PREVIEW));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo("{\"instructions\":\"Explain.\","
                + "\"text\":\"Company: Alpha\\n\",\"contentHash\":\"" + StandInExplanations.HASH
                + "\"}");
        assertThat(explanations.received).containsExactly(StandInExplanations.ID);
    }

    @Test
    void theConfirmedHashStartsARun() throws Exception {
        var response = call(json(CONFIRM));

        assertThat(response.getStatus()).isEqualTo(202);
        assertThat(response.getContentAsString())
                .isEqualTo("{\"runId\":\"" + StandInExplanations.RUN + "\"}");
        assertThat(explanations.received)
                .containsExactly(StandInExplanations.ID, StandInExplanations.HASH);
    }

    @Test
    void theLatestExplanationIsSent() throws Exception {
        assertThat(call(get(EXPLANATION)).getContentAsString()).isEqualTo("{\"asOf\":\"2026-06-30\","
                + "\"text\":\"Plain words.\",\"model\":\"made-up-model\","
                + "\"createdAt\":\"2026-06-30T10:15:30Z\",\"outOfDate\":true}");
    }

    @Test
    void whatIsNotThereIsNotFound() throws Exception {
        explanations.missing = true;

        assertProblem(call(get(PREVIEW)), 404, "There is no company " + ID);
        assertProblem(call(json(CONFIRM)), 404, "There is no company " + ID);
        assertProblem(call(get(EXPLANATION)), 404, "There is no explanation of this company");
    }

    @ParameterizedTest
    @ValueSource(strings = {"not json", "[]", "null", "{}", "{\"contentHash\":null}",
            "{\"contentHash\":7391}", "{\"contentHash\":\"7391\"}",
            "{\"contentHash\":\"abababababababababababababababababababababababababababababababab\",\"x\":7391}"})
    void aBodyThatIsNotAConfirmationIsRefusedAndNotRepeated(String body) throws Exception {
        var response = call(json(body));

        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("7391");
        assertThat(explanations.received).isEmpty();
    }

    @Test
    void aChangedPreviewAndARefusalAreConflictsWithTheirReason() throws Exception {
        explanations.failure = new ExplanationChangedException();
        assertProblem(call(json(CONFIRM)), 409, "The figures have changed since the preview");

        explanations.failure = new ExplanationUnavailableException("The model is off or not set up");
        assertProblem(call(json(CONFIRM)), 409, "The model is off or not set up");

        explanations.failure = new ScreeningUnavailableException();
        for (var request : List.of(get(PREVIEW), json(CONFIRM))) {
            assertProblem(call(request), 409, "Company figures and prices are not stored yet");
        }
    }

    @Test
    void anUnexpectedFailureSaysAndLogsNothingAboutTheInside(CapturedOutput output)
            throws Exception {
        explanations.failure = new IllegalStateException("Failing row (7391) at jdbc:postgresql");

        var response = call(get(PREVIEW));

        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("jdbc", "7391", "Exception");
        assertThat(output.getAll()).contains("IllegalStateException")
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

    private static MockHttpServletRequestBuilder json(String body) {
        return post(EXPLANATION).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletResponse call(MockHttpServletRequestBuilder request) throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new AnalysisController(explanations))
                .setControllerAdvice(new AnalysisExceptionHandler())
                .build();
        return mvc.perform(request).andReturn().getResponse();
    }
}
