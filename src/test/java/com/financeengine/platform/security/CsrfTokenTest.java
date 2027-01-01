package com.financeengine.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** No handler is mapped, so a request that gets past the security rules answers 404. */
class CsrfTokenTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    static class Web {
    }

    private final AnnotationConfigWebApplicationContext context =
            new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Web.class, SecurityConfiguration.class);
        context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class))
                .build();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    /** A page's requests run side by side; a replaced token leaves a POST's header behind its cookie. */
    @Test
    void anAuthenticatedReadKeepsTheTokenTheBrowserHolds() throws Exception {
        var response = send(asOwner(get("/anything")).cookie(cookie(TOKEN)));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(tokenCookies(response)).isEmpty();
    }

    @Test
    void anAcceptedChangeKeepsTheTokenTheBrowserHolds() throws Exception {
        var response = send(asOwner(post("/anything")).cookie(cookie(TOKEN)).header("X-XSRF-TOKEN", TOKEN));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(tokenCookies(response)).isEmpty();
    }

    @Test
    void aBrowserWithoutATokenIsGivenOneItsScriptCanRead() throws Exception {
        var cookies = tokenCookies(send(asOwner(get("/anything"))));

        assertThat(cookies).singleElement().asString()
                .matches("XSRF-TOKEN=[^;]+; Path=/");
    }

    @Test
    void aChangeWithoutTheMatchingTokenIsRefused() throws Exception {
        assertThat(send(asOwner(post("/anything"))).getStatus()).isEqualTo(403);
        assertThat(send(asOwner(post("/anything")).cookie(cookie(TOKEN))).getStatus()).isEqualTo(403);
        assertThat(send(asOwner(post("/anything")).header("X-XSRF-TOKEN", TOKEN)).getStatus())
                .isEqualTo(403);
        assertThat(send(asOwner(post("/anything")).cookie(cookie(TOKEN))
                .header("X-XSRF-TOKEN", "another")).getStatus()).isEqualTo(403);
    }

    private static Cookie cookie(String token) {
        return new Cookie("XSRF-TOKEN", token);
    }

    private static MockHttpServletRequestBuilder asOwner(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder()
                .encodeToString(("owner:" + PASSWORD).getBytes(StandardCharsets.UTF_8)));
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }

    private static List<String> tokenCookies(MockHttpServletResponse response) {
        return response.getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(value -> value.startsWith("XSRF-TOKEN="))
                .toList();
    }
}
