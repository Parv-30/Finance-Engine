package com.financeengine.web.internal.interests;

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
import com.financeengine.interests.api.GraphAdmin;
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

/** The application's own security rules in front of the interests requests, without a database. */
class InterestsApiSecurityTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";
    private static final String COMPANY = "/api/v1/companies/00000000-0000-0000-0000-000000000001/topics";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final StandInInterests standIn = new StandInInterests();
    private final AnnotationConfigWebApplicationContext context =
            new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, InterestsController.class, SuggestionController.class,
                CompanyTopicsController.class, GraphController.class, InterestsExceptionHandler.class);
        context.addBeanFactoryPostProcessor(beans -> {
            beans.registerSingleton("standIn", standIn);
            beans.registerSingleton("graph", (GraphAdmin) () -> standIn.received.add("rebuild"));
        });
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
    @ValueSource(strings = {"/api/v1/interests", "/api/v1/suggestions?type=FUND", COMPANY})
    void readingNeedsTheLogin(String path) throws Exception {
        assertThat(status(call("GET", path, ""))).isEqualTo(401);
        assertThat(status(loggedIn(call("GET", path, ""), "wrong"))).isEqualTo(401);
        assertThat(standIn.received).isEmpty();

        assertThat(status(loggedIn(call("GET", path, ""), PASSWORD))).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "POST|/api/v1/interests/hint/match|{\"text\":\"a\",\"useModel\":false}|200",
        "PUT|/api/v1/interests/hint|{\"topics\":[]}|204",
        "POST|/api/v1/interests/activity|{\"kind\":\"OPENED\",\"type\":\"FUND\",\"id\":\"1\"}|202",
        "DELETE|/api/v1/interests|{}|204",
        "PUT|/api/v1/companies/00000000-0000-0000-0000-000000000001/topics|{\"topics\":[]}|204",
        "POST|/api/v1/interests/graph/rebuild|{}|202"
    })
    void aChangeNeedsTheLoginAndTheCsrfToken(String method, String path, String body, int done)
            throws Exception {
        assertThat(status(withToken(call(method, path, body)))).isEqualTo(401);
        assertThat(status(loggedIn(call(method, path, body), PASSWORD))).isEqualTo(403);
        assertThat(standIn.received).isEmpty();

        assertThat(status(withToken(loggedIn(call(method, path, body), PASSWORD)))).isEqualTo(done);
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
