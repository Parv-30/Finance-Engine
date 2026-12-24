package com.financeengine.web.internal.filings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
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

/** The application's own security rules in front of the filing requests, without a database. */
class FilingsApiSecurityTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";
    private static final String ID = "00000000-0000-0000-0000-000000000001";
    private static final String OF_COMPANY = "/api/v1/companies/" + ID;
    private static final String DOCUMENT = "/api/v1/documents/" + ID;
    private static final String STATEMENT = "/api/v1/statements/" + ID;
    private static final String SITE_BODY = """
            {"listingUrl":"https://example.test/investors","documentHosts":[],"termsUrl":null,"termsReadOn":null,
             "termsNote":null,"verdict":null,"riskAcceptedOn":null}""";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final StandInFilings filings = new StandInFilings();
    private final StandInReads reads = new StandInReads();
    private final StandInAccuracy accuracy = new StandInAccuracy();
    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;
    @TempDir
    private Path directory;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, SiteController.class, DocumentController.class, StatementController.class,
                ReadController.class, AccuracyController.class, FilingsExceptionHandler.class);
        context.addBeanFactoryPostProcessor(beans -> beans.registerSingleton("accuracy", accuracy));
        context.addBeanFactoryPostProcessor(beans -> beans.registerSingleton("filings", filings));
        context.addBeanFactoryPostProcessor(beans -> beans.registerSingleton("reads", reads));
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
    @ValueSource(strings = {OF_COMPANY + "/site", OF_COMPANY + "/documents", OF_COMPANY + "/statements",
        "/api/v1/statements/held", DOCUMENT + "/content", "/api/v1/filings/reads", "/api/v1/filings/reads/" + ID,
        "/api/v1/filings/reads/" + ID + "/sheet", DOCUMENT + "/pages/1/image",
        "/api/v1/filings/accuracy"})
    void readingNeedsTheLogin(String path) throws Exception {
        filings.file = Files.writeString(directory.resolve("stored"), "made up");

        assertThat(status(call("GET", path, ""))).isEqualTo(401);
        assertThat(status(loggedIn(call("GET", path, ""), "wrong"))).isEqualTo(401);
        assertThat(filings.received).isEmpty();
        assertThat(reads.received).isEmpty();
        assertThat(accuracy.asked).isZero();

        assertThat(status(loggedIn(call("GET", path, ""), PASSWORD))).isEqualTo(200);
    }

    static Stream<Arguments> changes() {
        return Stream.of(
                arguments("PUT", OF_COMPANY + "/site", SITE_BODY, 200),
                arguments("POST", OF_COMPANY + "/site/collect", "", 202),
                arguments("PUT", DOCUMENT, "{\"kind\":\"OTHER\",\"publishedOn\":null}", 200),
                arguments("POST", "/api/v1/filings/inbox-scan", "", 200),
                arguments("POST", "/api/v1/filings/sheets-import", "", 200),
                arguments("POST", DOCUMENT + "/read-xbrl", "", 200),
                arguments("POST", STATEMENT + "/accept", "{\"note\":\"checked\"}", 200),
                arguments("POST", STATEMENT + "/reject", "", 200),
                arguments("POST", DOCUMENT + "/reads", "{\"periodEnd\":\"2025-03-31\",\"basis\":\"STANDALONE\"}", 202));
    }

    @ParameterizedTest
    @MethodSource("changes")
    void aChangeNeedsTheLoginAndTheCsrfToken(String method, String path, String body, int done) throws Exception {
        assertThat(status(withToken(call(method, path, body)))).isEqualTo(401);
        assertThat(status(loggedIn(call(method, path, body), PASSWORD))).isEqualTo(403);
        assertThat(status(loggedIn(call(method, path, body), PASSWORD)
                .cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", "another"))).isEqualTo(403);
        assertThat(filings.received).isEmpty();
        assertThat(reads.received).isEmpty();

        assertThat(status(withToken(loggedIn(call(method, path, body), PASSWORD)))).isEqualTo(done);
    }

    private static MockHttpServletRequestBuilder call(String method, String path, String body) {
        var call = request(HttpMethod.valueOf(method), path);
        return body.isEmpty() ? call : call.contentType(MediaType.APPLICATION_JSON).content(body);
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
