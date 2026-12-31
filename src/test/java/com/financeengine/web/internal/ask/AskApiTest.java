package com.financeengine.web.internal.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(OutputCaptureExtension.class)
class AskApiTest {

    private static final String SECRET = "Zyxwvut";

    private final MadeUpData data = new MadeUpData();
    private final AnnotationConfigApplicationContext context = data.context();
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(context.getBean(AskController.class))
            .setControllerAdvice(context.getBean(AskExceptionHandler.class))
            .build();

    @AfterEach
    void stop() {
        context.close();
    }

    @Test
    void sendsTheAnswerAsTheContractSays() throws Exception {
        MockHttpServletResponse response = ask("{\"question\":\"profit of Alpha Steel\"}");

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).contains("\"topic\":\"COMPANY_FIGURE\"",
                "\"value\":\"12340000000\"", "\"unit\":\"INR\"", "\"writtenBy\":\"CODE\"", "\"sources\":[1]",
                "\"n\":1", "\"kind\":\"STATEMENT_PAGE\"", "\"asOf\":\"2026-05-20\"", "\"choices\":[]",
                "\"missing\":[]");
    }

    @Test
    void leavesOutValueAndUnitForText() throws Exception {
        assertThat(ask("{\"question\":\"what is P/E\"}").getContentAsString())
                .doesNotContain("\"value\"", "\"unit\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"question\":\"\"}", "{\"question\":\"   \"}", "{\"question\":5}",
            "{\"question\":null}", "[]", "not json " + SECRET})
    void refusesAnythingButAQuestion(String body) throws Exception {
        MockHttpServletResponse response = ask(body);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).doesNotContain(SECRET);
    }

    @Test
    void takesAtMost300Characters() throws Exception {
        assertThat(ask("{\"question\":\"" + "a".repeat(300) + "\"}").getStatus()).isEqualTo(200);
        assertThat(ask("{\"question\":\"" + "a".repeat(301) + "\"}").getStatus()).isEqualTo(400);
    }

    @Test
    void theQuestionIsNeverLogged(CapturedOutput output) throws Exception {
        ask("{\"question\":\"nav of " + SECRET + " fund\"}");
        ask("{\"question\":\"" + SECRET);
        doThrow(new IllegalStateException("could not search for " + SECRET))
                .when(data.navs).search(any(), anyInt());

        MockHttpServletResponse failed = ask("{\"question\":\"nav of " + SECRET + " fund\"}");

        assertThat(failed.getStatus()).isEqualTo(500);
        assertThat(failed.getContentAsString()).doesNotContainIgnoringCase(SECRET);
        assertThat(output.getAll()).doesNotContainIgnoringCase(SECRET).contains("IllegalStateException");
    }

    private MockHttpServletResponse ask(String body) throws Exception {
        return mvc.perform(post("/api/v1/ask").contentType(MediaType.APPLICATION_JSON).content(body))
                .andReturn()
                .getResponse();
    }
}
