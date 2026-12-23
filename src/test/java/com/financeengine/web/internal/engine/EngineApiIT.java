package com.financeengine.web.internal.engine;

import static com.financeengine.web.internal.engine.WebTestWorkflows.DAILY;
import static com.financeengine.web.internal.engine.WebTestWorkflows.FLOW;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.support.DatabaseTest;
import com.jayway.jsonpath.JsonPath;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** The five workflow and run endpoints. Closed afterwards, so the workers do not outlive this class. */
@DatabaseTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(WebTestWorkflows.class)
@TestPropertySource(properties = {
        "finance.engine.workers.enabled=true",
        "finance.engine.workers.poll=20ms"})
@DirtiesContext
class EngineApiIT {

    private static final String START = "/api/v1/workflows/" + FLOW + "/runs";
    private static final String SOME_ID = "00000000-0000-0000-0000-000000000001";

    @Autowired
    private Environment environment;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WorkflowLauncher launcher;

    private EngineApiClient api;

    @BeforeEach
    void connect() {
        api = new EngineApiClient(environment.getRequiredProperty("local.server.port"));
        WebTestWorkflows.BROKEN.set(false);
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /api/v1/workflows",
            "POST, /api/v1/workflows/test.web-flow/runs",
            "GET, /api/v1/runs",
            "GET, /api/v1/runs/" + SOME_ID,
            "POST, /api/v1/runs/" + SOME_ID + "/retry"})
    void everyEndpointNeedsTheLogin(String method, String path) throws Exception {
        var request = EngineApiClient.withCsrfToken(api.anonymous(path))
                .method(method, HttpRequest.BodyPublishers.noBody());

        assertThat(api.send(request).statusCode()).isEqualTo(401);
        assertThat(runCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {START, "/api/v1/runs/" + SOME_ID + "/retry"})
    void aPostWithoutACsrfTokenIsForbidden(String path) throws Exception {
        var request = api.asOwner(path).POST(HttpRequest.BodyPublishers.noBody());

        assertThat(api.send(request).statusCode()).isEqualTo(403);
        assertThat(runCount()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {START, "/api/v1/runs/" + SOME_ID + "/retry"})
    void aPostWithAWrongCsrfTokenIsForbidden(String path) throws Exception {
        var request = api.asOwner(path)
                .header("Cookie", "XSRF-TOKEN=one")
                .header("X-XSRF-TOKEN", "another")
                .POST(HttpRequest.BodyPublishers.noBody());

        assertThat(api.send(request).statusCode()).isEqualTo(403);
        assertThat(runCount()).isZero();
    }

    @Test
    void workflowsShowTheirDailyZoneAndLastScheduledDate() throws Exception {
        launcher.start(DAILY, "daily:2026-12-22", "{}");

        var response = api.get("/api/v1/workflows");

        assertThat(response.statusCode()).isEqualTo(200);
        List<Map<String, Object>> daily = JsonPath.read(response.body(), "$[?(@.name=='" + DAILY + "')]");
        assertThat(daily).singleElement().isEqualTo(Map.of(
                "name", DAILY, "version", 1, "dailyZone", "Asia/Kolkata", "lastScheduledDate", "2026-12-22"));
        List<String> unscheduled = JsonPath.read(response.body(),
                "$[?(@.name=='" + FLOW + "' && @.dailyZone==null && @.lastScheduledDate==null)].name");
        assertThat(unscheduled).containsExactly(FLOW);
    }

    @Test
    void startingWithARunKeyStoresItAsManualAndARepeatReturnsTheSameRun() throws Exception {
        var first = api.post(START, "{\"runKey\":\"Month-End-1\"}");
        String runId = JsonPath.read(first.body(), "$.runId");

        assertThat(first.statusCode()).isEqualTo(202);
        assertThat(api.start(FLOW, "{\"runKey\":\"Month-End-1\"}")).hasToString(runId);
        assertThat(runKeys()).containsExactly("manual:Month-End-1");
        // The run takes the trace ID of the request that started it.
        assertThat(jdbc.sql("select trace_id from engine.workflow_run").query(String.class).single())
                .isEqualTo(first.headers().firstValue("X-Trace-Id").orElseThrow());
    }

    @Test
    void theLongestRunKeyIsAccepted() throws Exception {
        api.start(FLOW, "{\"runKey\":\"" + "k".repeat(64) + "\"}");

        assertThat(runKeys()).containsExactly("manual:" + "k".repeat(64));
    }

    @Test
    void startingWithoutARunKeyMakesANewRunEachTime() throws Exception {
        UUID withoutBody = api.start(FLOW, null);
        UUID withEmptyObject = api.start(FLOW, "{}");

        assertThat(withoutBody).isNotEqualTo(withEmptyObject);
        assertThat(runKeys()).hasSize(2).doesNotHaveDuplicates()
                .allMatch(key -> key.matches("manual:[A-Za-z0-9-]{1,64}"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"runKey\":\"\"}",
            "{\"runKey\":\"a b\"}",
            "{\"runKey\":\"daily:2026-12-23\"}",
            "{\"runKey\":\"a\\n\"}",
            "{\"runKey\":\"\\u00e9\"}",
            "{\"runKey\":\"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\"}",
            "{\"runKey\":5}",
            "{\"runKey\":[\"a\"]}",
            "{\"runkey\":\"a\"}",
            "{\"runKey\":\"a\",\"input\":\"{}\"}",
            "[]",
            "\"a\"",
            "{\"runKey\":"})
    void anInvalidStartBodyIsRejected(String body) throws Exception {
        assertProblem(api.post(START, body), 400);
        assertThat(runCount()).isZero();
    }

    @Test
    void aBodyThatIsNotJsonIsRejected() throws Exception {
        var request = EngineApiClient.withCsrfToken(api.asOwner(START))
                .header("Content-Type", "text/plain")
                .POST(HttpRequest.BodyPublishers.ofString("runKey=a"));

        assertProblem(api.send(request), 415);
        assertThat(runCount()).isZero();
    }

    @Test
    void startingAnUnknownWorkflowIsNotFound() throws Exception {
        assertProblem(api.post("/api/v1/workflows/test.unknown/runs", null), 404);
        assertThat(runCount()).isZero();
    }

    @Test
    void runsAreListedNewestFirstAndFiltered() throws Exception {
        UUID succeeded = api.start(FLOW, "{\"runKey\":\"one\"}");
        api.awaitStatus(succeeded, "SUCCEEDED");
        WebTestWorkflows.BROKEN.set(true);
        UUID failed = api.start(FLOW, "{\"runKey\":\"two\"}");
        api.awaitStatus(failed, "FAILED");
        UUID daily = launcher.start(DAILY, "daily:2026-12-22", "{}");
        api.awaitStatus(daily, "SUCCEEDED");

        assertThat(listed("")).containsExactly(daily, failed, succeeded);
        assertThat(listed("?workflow=" + FLOW)).containsExactly(failed, succeeded);
        assertThat(listed("?status=FAILED")).containsExactly(failed);
        assertThat(listed("?workflow=" + DAILY + "&status=SUCCEEDED")).containsExactly(daily);
        assertThat(listed("?workflow=test.unknown")).isEmpty();
        assertThat(listed("?workflow=&status=")).hasSize(3);
        assertThat(listed("?limit=1")).containsExactly(daily);
        assertThat(listed("?limit=200")).hasSize(3);
        Map<String, Object> summary = JsonPath.read(api.get("/api/v1/runs?status=FAILED").body(), "$[0]");
        assertThat(summary).containsOnlyKeys("id", "workflowName", "workflowVersion", "runKey", "status",
                        "traceId", "createdAt", "finishedAt")
                .containsEntry("workflowName", FLOW)
                .containsEntry("runKey", "manual:two")
                .containsEntry("status", "FAILED");
    }

    @Test
    void theListHoldsFiftyRunsUnlessAskedForMore() throws Exception {
        for (int i = 0; i < 51; i++) {
            launcher.start(FLOW, "run-" + i, "{}");
        }

        assertThat(listed("")).hasSize(50);
        assertThat(listed("?limit=51")).hasSize(51);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "limit=0", "limit=201", "limit=-1", "limit=abc", "limit=99999999999",
            "status=BROKEN", "workflow=a%00b", "workflow=a%20b"})
    void anInvalidListQueryIsRejected(String query) throws Exception {
        assertProblem(api.get("/api/v1/runs?" + query), 400);
    }

    @Test
    void aRunShowsItsStepsOutputsAttemptsAndErrors() throws Exception {
        UUID succeeded = api.start(FLOW, null);
        api.awaitStatus(succeeded, "SUCCEEDED");
        WebTestWorkflows.BROKEN.set(true);
        UUID failed = api.start(FLOW, null);
        api.awaitStatus(failed, "FAILED");

        String done = api.get("/api/v1/runs/" + succeeded).body();
        String dead = api.get("/api/v1/runs/" + failed).body();

        assertThat(JsonPath.<String>read(done, "$.steps[0].output")).isEqualTo("{\"inserted\":3}");
        assertThat(JsonPath.<String>read(dead, "$.run.id")).isEqualTo(failed.toString());
        assertThat(JsonPath.<String>read(dead, "$.steps[0].name")).isEqualTo("load");
        assertThat(JsonPath.<String>read(dead, "$.steps[0].status")).isEqualTo("DEAD");
        assertThat(JsonPath.<String>read(dead, "$.steps[0].lastError")).contains("made-up failure");
        assertThat(JsonPath.<String>read(dead, "$.steps[0].attempts[0].outcome")).isEqualTo("FAILED");
        assertThat(JsonPath.<String>read(dead, "$.steps[0].attempts[0].error")).contains("made-up failure");
    }

    @Test
    void aFailedRunIsRetried() throws Exception {
        WebTestWorkflows.BROKEN.set(true);
        UUID runId = api.start(FLOW, null);
        api.awaitStatus(runId, "FAILED");
        WebTestWorkflows.BROKEN.set(false);

        var response = api.post("/api/v1/runs/" + runId + "/retry", null);

        assertThat(response.statusCode()).isEqualTo(202);
        assertThat(response.body()).isEmpty();
        api.awaitStatus(runId, "SUCCEEDED");
    }

    @Test
    void retryingARunThatHasNotFailedIsAConflict() throws Exception {
        UUID runId = api.start(FLOW, null);
        api.awaitStatus(runId, "SUCCEEDED");

        assertProblem(api.post("/api/v1/runs/" + runId + "/retry", null), 409);
    }

    @Test
    void anUnknownRunIsNotFound() throws Exception {
        assertProblem(api.get("/api/v1/runs/" + SOME_ID), 404);
        assertProblem(api.post("/api/v1/runs/" + SOME_ID + "/retry", null), 404);
    }

    @Test
    void aRunIdThatIsNotAUuidIsRejected() throws Exception {
        assertProblem(api.get("/api/v1/runs/abc"), 400);
        assertProblem(api.post("/api/v1/runs/abc/retry", null), 400);
    }

    @ParameterizedTest
    @CsvSource({
            "DELETE, /api/v1/workflows",
            "GET, /api/v1/workflows/test.web-flow/runs",
            "POST, /api/v1/runs",
            "GET, /api/v1/runs/" + SOME_ID + "/retry"})
    void aWrongMethodIsAProblem(String method, String path) throws Exception {
        var request = EngineApiClient.withCsrfToken(api.asOwner(path))
                .method(method, HttpRequest.BodyPublishers.noBody());

        assertProblem(api.send(request), 405);
    }

    /** The general handler for refused requests must leave these to the engine's handler. */
    @Test
    void refusalsKeepTheEnginesWording() throws Exception {
        UUID runId = api.start(FLOW, null);
        api.awaitStatus(runId, "SUCCEEDED");

        assertDetail(api.post("/api/v1/workflows/test.unknown/runs", null), "No workflow has this name");
        assertDetail(api.get("/api/v1/runs/" + SOME_ID), "No run has this id");
        assertDetail(api.post("/api/v1/runs/" + runId + "/retry", null), "The run has not failed");
        assertDetail(api.get("/api/v1/runs?limit=0"), "limit must be from 1 to 200");
    }

    private static void assertDetail(HttpResponse<String> response, String detail) {
        assertThat(JsonPath.<String>read(response.body(), "$.detail")).isEqualTo(detail);
    }

    private static void assertProblem(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(JsonPath.<Integer>read(response.body(), "$.status")).isEqualTo(status);
        assertThat(response.body()).doesNotContain("Exception", "com.financeengine", "org.springframework",
                "tools.jackson", "java.", "select ");
    }

    private List<UUID> listed(String query) throws Exception {
        var response = api.get("/api/v1/runs" + query);
        assertThat(response.statusCode()).isEqualTo(200);
        return JsonPath.<List<String>>read(response.body(), "$[*].id").stream().map(UUID::fromString).toList();
    }

    private List<String> runKeys() {
        return jdbc.sql("select run_key from engine.workflow_run").query(String.class).list();
    }

    private int runCount() {
        return runKeys().size();
    }
}
