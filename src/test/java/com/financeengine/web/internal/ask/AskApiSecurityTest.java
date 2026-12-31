package com.financeengine.web.internal.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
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

/** The application's own security rules in front of Ask, without a database. */
class AskApiSecurityTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, AskController.class, AskExceptionHandler.class);
        AskService service = new MadeUpData().context().getBean(AskService.class);
        context.addBeanFactoryPostProcessor(beans -> beans.registerSingleton("askService", service));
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
    void asksOnlyWithTheLoginAndTheCsrfToken() throws Exception {
        assertThat(status(withToken(call()))).isEqualTo(401);
        assertThat(status(loggedIn(call(), "wrong"))).isIn(401, 403);
        assertThat(status(loggedIn(call(), PASSWORD))).isEqualTo(403);
        assertThat(status(withToken(loggedIn(call(), PASSWORD)))).isEqualTo(200);
    }

    private static MockHttpServletRequestBuilder call() {
        return request(HttpMethod.POST, "/api/v1/ask").contentType(MediaType.APPLICATION_JSON)
                .content("{\"question\":\"what is a SIP\"}");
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
