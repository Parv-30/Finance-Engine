package com.financeengine.web.internal.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** The application's own security rules in front of the analysis requests, without a database. */
class AnalysisApiSecurityTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";
    private static final String EXPLANATION =
            "/api/v1/companies/" + StandInExplanations.ID + "/explanation";
    private static final String NOTES =
            "/api/v1/documents/" + StandInReportNotes.DOCUMENT + "/notes";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final StandInExplanations explanations = new StandInExplanations();
    private final StandInReportNotes notes = new StandInReportNotes();
    private final AnnotationConfigWebApplicationContext context =
            new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, AnalysisController.class, NotesController.class,
                AnalysisExceptionHandler.class);
        context.addBeanFactoryPostProcessor(
                beans -> beans.registerSingleton("explanations", explanations));
        context.addBeanFactoryPostProcessor(
                beans -> beans.registerSingleton("reportNotes", notes));
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class))
                .build();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    @Test
    void readingNeedsTheLogin() throws Exception {
        for (String path : List.of("/api/v1/analysis/state", EXPLANATION, EXPLANATION + "/preview")) {
            assertThat(status(call("GET", path, ""))).isEqualTo(401);
            assertThat(status(loggedIn(call("GET", path, ""), "wrong"))).isEqualTo(401);
            assertThat(explanations.received).isEmpty();

            assertThat(status(loggedIn(call("GET", path, ""), PASSWORD))).isEqualTo(200);
            explanations.received.clear();
        }
    }

    @Test
    void askingNeedsTheLoginAndTheCsrfToken() throws Exception {
        String body = "{\"contentHash\":\"" + StandInExplanations.HASH + "\"}";

        assertThat(status(withToken(call("POST", EXPLANATION, body)))).isEqualTo(401);
        assertThat(status(loggedIn(call("POST", EXPLANATION, body), PASSWORD))).isEqualTo(403);
        assertThat(explanations.received).isEmpty();

        assertThat(status(withToken(loggedIn(call("POST", EXPLANATION, body), PASSWORD))))
                .isEqualTo(202);
    }

    @Test
    void riskNotesNeedTheLoginAndSendingThemTheCsrfTokenToo() throws Exception {
        String company = "/api/v1/companies/" + StandInReportNotes.COMPANY + "/notes";
        for (String path : List.of(company, NOTES + "/preview?pages=3")) {
            assertThat(status(call("GET", path, ""))).isEqualTo(401);
            assertThat(notes.received).isEmpty();
            assertThat(status(loggedIn(call("GET", path, ""), PASSWORD))).isEqualTo(200);
            notes.received.clear();
        }
        String body = "{\"pages\":[3],\"contentHash\":\"" + StandInReportNotes.HASH + "\"}";

        assertThat(status(withToken(call("POST", NOTES, body)))).isEqualTo(401);
        assertThat(status(loggedIn(call("POST", NOTES, body), PASSWORD))).isEqualTo(403);
        assertThat(notes.received).isEmpty();

        assertThat(status(withToken(loggedIn(call("POST", NOTES, body), PASSWORD))))
                .isEqualTo(202);
    }

    private static MockHttpServletRequestBuilder call(String method, String path, String body) {
        return request(HttpMethod.valueOf(method), path).contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static MockHttpServletRequestBuilder loggedIn(MockHttpServletRequestBuilder request,
            String password) {
        return request.header(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder()
                .encodeToString(("owner:" + password).getBytes(StandardCharsets.UTF_8)));
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", TOKEN);
    }

    private int status(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getStatus();
    }
}
