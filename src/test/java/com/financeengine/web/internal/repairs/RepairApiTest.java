package com.financeengine.web.internal.repairs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.Repair;
import com.financeengine.engine.api.RepairNotFoundException;
import com.financeengine.engine.api.RepairNotOpenException;
import com.financeengine.engine.api.RepairStatus;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/** The repair requests behind the application's own security rules, without a database. */
class RepairApiTest {

    private static final String PASSWORD = "test-only-app-password";
    private static final String TOKEN = "made-up-token";
    private static final String REPAIRS = "/api/v1/repairs";
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID RUN = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final String APPROVE = REPAIRS + "/" + ID + "/approve";
    private static final String REJECT = REPAIRS + "/" + ID + "/reject";
    private static final String INTERNAL = "holding 98765.43 at jdbc:postgresql://localhost";

    // Not a @Configuration, so that no application test picks it up by scanning.
    @EnableWebMvc
    @EnableWebSecurity
    @ComponentScan("com.financeengine.platform.security")
    static class Secured {
    }

    private final StandInRepairs repairs = new StandInRepairs();
    private final AnnotationConfigWebApplicationContext context =
            new AnnotationConfigWebApplicationContext();
    private MockMvc mvc;

    @BeforeEach
    void start() {
        context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources()
                .addFirst(new MapPropertySource("made-up", Map.of("APP_PASSWORD", PASSWORD)));
        context.register(Secured.class, RepairController.class, RepairExceptionHandler.class);
        context.addBeanFactoryPostProcessor(beans -> beans.registerSingleton("repairs", repairs));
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
    void everyRequestNeedsTheLogin() throws Exception {
        assertThat(send(call("GET", REPAIRS)).getStatus()).isEqualTo(401);
        assertThat(send(loggedIn(call("GET", REPAIRS), "wrong")).getStatus()).isEqualTo(401);
        for (String path : List.of(APPROVE, REJECT)) {
            assertThat(send(withToken(call("POST", path))).getStatus()).isEqualTo(401);
        }
        assertThat(repairs.received).isEmpty();
    }

    @Test
    void decidingNeedsTheCsrfToken() throws Exception {
        for (String path : List.of(APPROVE, REJECT)) {
            assertThat(send(loggedIn(call("POST", path), PASSWORD)).getStatus()).isEqualTo(403);
        }
        assertThat(repairs.received).isEmpty();
    }

    @Test
    void theListShowsEachRepairWithItsEvidenceAsJson() throws Exception {
        repairs.stored = List.of(
                new Repair(ID, RUN, "made-up.workflow", "load", RepairStatus.PROPOSED, ProposedBy.RULES,
                        null, "{\"rows\": 3}", Instant.parse("2026-01-02T03:04:05Z"), null),
                new Repair(RUN, ID, "made-up.workflow", "load", RepairStatus.NOT_REPAIRABLE, null,
                        "The file is empty", null, Instant.parse("2026-01-01T00:00:00Z"),
                        Instant.parse("2026-01-01T00:00:01Z")));

        var response = send(owner("GET", REPAIRS));

        assertThat(response.getStatus()).isEqualTo(200);
        Map<String, Object> proposed = JsonPath.read(response.getContentAsString(), "$[0]");
        assertThat(proposed).containsOnlyKeys("id", "runId", "workflowName", "stepName", "status",
                        "proposedBy", "reason", "evidence", "createdAt", "decidedAt")
                .containsEntry("id", ID.toString())
                .containsEntry("runId", RUN.toString())
                .containsEntry("workflowName", "made-up.workflow")
                .containsEntry("stepName", "load")
                .containsEntry("status", "PROPOSED")
                .containsEntry("proposedBy", "RULES")
                .containsEntry("reason", null)
                .containsEntry("evidence", Map.of("rows", 3))
                .containsEntry("createdAt", "2026-01-02T03:04:05Z")
                .containsEntry("decidedAt", null);
        Map<String, Object> refused = JsonPath.read(response.getContentAsString(), "$[1]");
        assertThat(refused).containsEntry("proposedBy", null)
                .containsEntry("evidence", null)
                .containsEntry("reason", "The file is empty")
                .containsEntry("decidedAt", "2026-01-01T00:00:01Z");
    }

    @Test
    void theListHoldsFiftyUnlessAskedForOtherwise() throws Exception {
        for (String query : List.of("", "?limit=1", "?limit=200")) {
            assertThat(send(owner("GET", REPAIRS + query)).getStatus()).isEqualTo(200);
        }

        assertThat(repairs.received).containsExactly("list 50", "list 1", "list 200");
    }

    @ParameterizedTest
    @ValueSource(strings = {"limit=0", "limit=201", "limit=abc"})
    void aLimitOutOfRangeIsRejected(String query) throws Exception {
        assertProblem(send(owner("GET", REPAIRS + "?" + query)), 400);
        assertThat(repairs.received).isEmpty();
    }

    @Test
    void approvingIsAcceptedAndRejectingHasNoContent() throws Exception {
        var approved = send(owner("POST", APPROVE));
        var rejected = send(owner("POST", REJECT));

        assertThat(approved.getStatus()).isEqualTo(202);
        assertThat(rejected.getStatus()).isEqualTo(204);
        assertThat(approved.getContentAsString() + rejected.getContentAsString()).isEmpty();
        assertThat(repairs.received).containsExactly("approve " + ID, "reject " + ID);
    }

    @Test
    void anUnknownRepairIsNotFound() throws Exception {
        repairs.failure = new RepairNotFoundException(ID);

        for (String path : List.of(APPROVE, REJECT)) {
            assertProblem(send(owner("POST", path)), 404);
        }
    }

    @Test
    void aRepairAlreadyDecidedIsAConflict() throws Exception {
        repairs.failure = new RepairNotOpenException(ID);

        for (String path : List.of(APPROVE, REJECT)) {
            assertProblem(send(owner("POST", path)), 409);
        }
    }

    @Test
    void aMalformedIdIsRejected() throws Exception {
        assertProblem(send(owner("POST", REPAIRS + "/abc/approve")), 400);
        assertThat(repairs.received).isEmpty();
    }

    @Test
    void anUnexpectedFailureSaysNothingAboutTheInside() throws Exception {
        repairs.failure = new IllegalStateException(INTERNAL);

        for (var call : List.of(owner("GET", REPAIRS), owner("POST", APPROVE), owner("POST", REJECT))) {
            var response = send(call);

            assertProblem(response, 500);
            assertThat(response.getContentAsString()).doesNotContain("jdbc", "98765", "Exception");
        }
    }

    private static void assertProblem(MockHttpServletResponse response, int status) {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
    }

    private static MockHttpServletRequestBuilder call(String method, String path) {
        return request(HttpMethod.valueOf(method), path);
    }

    private static MockHttpServletRequestBuilder owner(String method, String path) {
        return withToken(loggedIn(call(method, path), PASSWORD));
    }

    private static MockHttpServletRequestBuilder loggedIn(MockHttpServletRequestBuilder request,
            String password) {
        return request.header(HttpHeaders.AUTHORIZATION, "Basic " + Base64.getEncoder()
                .encodeToString(("owner:" + password).getBytes(StandardCharsets.UTF_8)));
    }

    private static MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request) {
        return request.cookie(new Cookie("XSRF-TOKEN", TOKEN)).header("X-XSRF-TOKEN", TOKEN);
    }

    private MockHttpServletResponse send(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse();
    }
}
