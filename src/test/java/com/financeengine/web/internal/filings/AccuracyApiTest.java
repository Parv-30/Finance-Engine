package com.financeengine.web.internal.filings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** The accuracy request against a stand-in. Made-up values. */
class AccuracyApiTest {

    private final StandInAccuracy accuracy = new StandInAccuracy();

    @Test
    void theReportIsSentWithDecimalsAsStringsAndItsTotals() throws Exception {
        var response = call();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"currentVersion\":\"7\"", "\"switchedOnVersion\":\"\"",
                "\"filesNotRead\":4", "\"yearsHeldXbrl\":5",
                "\"statements\":2,\"statementsAccepted\":1,\"figures\":24,"
                        + "\"figuresAccepted\":11,\"figuresJudged\":13,"
                        + "\"uncheckedAccepted\":1,\"filesNotRead\":6",
                "\"reading\":{\"correct\":3,\"wrong\":1,\"missing\":2,\"total\":6}",
                "\"item\":\"EQUITY\",\"read\":\"20\",\"readUnitScale\":\"10000000\",\"xbrl\":\"300000000\","
                        + "\"xbrlUnitScale\":\"1\"",
                "\"page\":4,\"byChecks\":true");
    }

    @Test
    void aFailureSaysNothingOfItsCause() throws Exception {
        accuracy.failure = new IllegalStateException("secret7391");

        var response = call();

        assertThat(response.getStatus()).isEqualTo(500);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getContentAsString()).doesNotContain("7391");
    }

    private MockHttpServletResponse call() throws Exception {
        return MockMvcBuilders.standaloneSetup(new AccuracyController(accuracy))
                .setControllerAdvice(new FilingsExceptionHandler())
                .build()
                .perform(get("/api/v1/filings/accuracy"))
                .andReturn()
                .getResponse();
    }
}
