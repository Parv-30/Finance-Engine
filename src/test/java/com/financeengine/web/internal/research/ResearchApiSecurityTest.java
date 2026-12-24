package com.financeengine.web.internal.research;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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

/** The application's own security rules in front of the research requests, without a database. */
class ResearchApiSecurityTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";
    private static final String BODY = """
            {"name":"June","asOf":"2026-06-30","rules":{"industries":[],"minimumScores":{},\
            "excludedWarnings":[],"excludeStale":false}}""";
    private static final String RULE_SET = """
            {"name":"June","rules":{"industries":[],"minimumScores":{},"excludedWarnings":[],\
            "excludeStale":false}}""";
    private static final String SCREEN = """
            {"asOf":"2026-06-30","rules":{"industries":[],"minimumScores":{},\
            "excludedWarnings":[],"excludeStale":false}}""";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final StandInResearch research = new StandInResearch();
    private final AnnotationConfigWebApplicationContext context =
            new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, CompanyScoreController.class, ShortlistController.class,
                ResearchExceptionHandler.class);
        context.addBeanFactoryPostProcessor(
                beans -> beans.registerSingleton("research", research));
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class))
                .build();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/companies/00000000-0000-0000-0000-000000000001/score?asOf=2026-06-30",
        "/api/v1/research/rule-sets",
        "/api/v1/research/shortlists",
        "/api/v1/research/shortlists/00000000-0000-0000-0000-000000000001"
    })
    void readingNeedsTheLogin(String path) throws Exception {
        assertThat(status(call("GET", path, ""))).isEqualTo(401);
        assertThat(status(loggedIn(call("GET", path, ""), "wrong"))).isEqualTo(401);
        assertThat(research.received).isEmpty();

        assertThat(status(loggedIn(call("GET", path, ""), PASSWORD))).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource({"rule-sets, 201", "screen, 200", "shortlists, 201"})
    void aChangeNeedsTheLoginAndTheCsrfToken(String name, int done) throws Exception {
        String path = "/api/v1/research/" + name;
        String body = switch (name) {
            case "rule-sets" -> RULE_SET;
            case "screen" -> SCREEN;
            default -> BODY;
        };

        assertThat(status(withToken(call("POST", path, body)))).isEqualTo(401);
        assertThat(status(loggedIn(call("POST", path, body), PASSWORD))).isEqualTo(403);
        assertThat(status(loggedIn(call("POST", path, body), PASSWORD)
                .cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", "another")))
                .isEqualTo(403);
        assertThat(research.received).isEmpty();

        assertThat(status(withToken(loggedIn(call("POST", path, body), PASSWORD))))
                .isEqualTo(done);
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
