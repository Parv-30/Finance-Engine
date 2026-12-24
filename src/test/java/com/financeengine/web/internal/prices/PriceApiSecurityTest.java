package com.financeengine.web.internal.prices;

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

/** The application's own security rules in front of the price requests, without a database. */
class PriceApiSecurityTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";
    private static final String OF_COMPANY = "/api/v1/companies/00000000-0000-0000-0000-000000000001";
    private static final String BODY = """
            {"isin":"XX0000000001","exDate":"2025-01-02","kind":"DIVIDEND",
             "sourceUrl":"https://example.test/notice"}""";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final StandInPrices prices = new StandInPrices();
    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, PriceController.class, CompanyPriceController.class,
                PriceExceptionHandler.class);
        context.addBeanFactoryPostProcessor(beans -> beans.registerSingleton("prices", prices));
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
    @CsvSource({"/api/v1/prices/held", OF_COMPANY + "/actions",
        OF_COMPANY + "/prices?from=2025-01-01&to=2025-01-02"})
    void readingNeedsTheLogin(String path) throws Exception {
        assertThat(status(call("GET", path))).isEqualTo(401);
        assertThat(status(loggedIn(call("GET", path), "wrong"))).isEqualTo(401);
        assertThat(prices.received).isEmpty();

        assertThat(status(loggedIn(call("GET", path), PASSWORD))).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource({"/api/v1/prices/import, 200", "/api/v1/prices/held/3/accept, 204",
        "/api/v1/prices/held/3/reject, 204", OF_COMPANY + "/actions, 201", "/api/v1/actions/3/cancel, 200"})
    void aChangeNeedsTheLoginAndTheCsrfToken(String path, int done) throws Exception {
        assertThat(status(withToken(call("POST", path)))).isEqualTo(401);
        assertThat(status(loggedIn(call("POST", path), PASSWORD))).isEqualTo(403);
        assertThat(status(loggedIn(call("POST", path), PASSWORD)
                .cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", "another"))).isEqualTo(403);
        assertThat(prices.received).isEmpty();

        assertThat(status(withToken(loggedIn(call("POST", path), PASSWORD)))).isEqualTo(done);
    }

    private static MockHttpServletRequestBuilder call(String method, String path) {
        return request(HttpMethod.valueOf(method), java.net.URI.create(path))
                .contentType(MediaType.APPLICATION_JSON).content(BODY);
    }

    private static MockHttpServletRequestBuilder loggedIn(MockHttpServletRequestBuilder request, String password) {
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
