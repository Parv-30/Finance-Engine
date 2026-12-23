package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunDetail;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.StepStatus;
import com.financeengine.engine.api.StepView;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The workflow run by the engine, against a server on this machine. */
@DatabaseTest
@DirtiesContext
class NavWorkflowIT {

    private static final String WORKFLOW = "marketdata.nav-collection";
    private static final FakePublisher PUBLISHER = new FakePublisher();

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.latest-url", PUBLISHER::latestUrl);
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        registry.add("finance.marketdata.nav.min-rows", () -> "1");
        registry.add("finance.marketdata.nav.schedule-enabled", () -> "false");
        registry.add("finance.engine.scheduler.enabled", () -> "false");
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
    }

    @AfterAll
    static void stopPublisher() {
        PUBLISHER.close();
    }

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private EngineRuns runs;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void reset() {
        PUBLISHER.reset();
    }

    @Test
    void aRunStoresTheNavsAndShowsTheCountsOfEachLoad() throws Exception {
        RunDetail run = await(launcher.start(WORKFLOW, "manual:one", "{}"),
                detail -> detail.run().status() == RunStatus.SUCCEEDED);

        assertThat(run.steps().get(1).outputJson())
                .isEqualTo("{\"inserted\":3,\"held\":0,\"skippedZero\":1}");
        assertThat(run.steps().get(3).outputJson())
                .isEqualTo("{\"inserted\":3,\"held\":0,\"skippedZero\":1}");
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Kolkata"));
        assertThat(jdbc.sql("select covered_through from marketdata.nav_coverage").query(LocalDate.class).single())
                .isEqualTo(today);
        assertThat(PUBLISHER.requests()).hasSize(2);
        assertThat(PUBLISHER.requests().get(1)).startsWith("/history?frmdt=");
        String latest = sha256("LATEST");
        String history = sha256("HISTORY");
        assertThat(jdbc.sql("select event_type || ' ' || event_version || ' ' || aggregate_id from engine.outbox "
                        + "order by occurred_at").query(String.class).list())
                .containsExactly("marketdata.nav-updated 1 " + latest, "marketdata.nav-updated 1 " + history);
        assertThat(jdbc.sql("select payload from engine.outbox order by occurred_at").query(String.class).list())
                .containsExactly(payload("LATEST", latest, "2018-07-02", "2026-12-22"),
                        payload("HISTORY", history, "2026-12-21", "2026-12-21"));
    }

    @Test
    void aSecondRunOverTheSameFilesAddsNothingAndPublishesNothing() throws Exception {
        await(launcher.start(WORKFLOW, "manual:one", "{}"), d -> d.run().status() == RunStatus.SUCCEEDED);

        RunDetail second = await(launcher.start(WORKFLOW, "manual:two", "{}"),
                d -> d.run().status() == RunStatus.SUCCEEDED);

        assertThat(second.steps().get(1).outputJson()).startsWith("{\"inserted\":0,");
        assertThat(jdbc.sql("select count(*) from engine.outbox").query(Long.class).single()).isEqualTo(2);
        assertThat(jdbc.sql("select count(*) from marketdata.nav").query(Long.class).single()).isEqualTo(6);
    }

    @Test
    void aFailedDownloadWhileTheSourceIsReachableUsesAnAttempt() throws Exception {
        PUBLISHER.answer(500);

        RunDetail run = await(launcher.start(WORKFLOW, "manual:one", "{}"),
                d -> d.steps().getFirst().lastError() != null);

        StepView fetch = run.steps().getFirst();
        assertThat(fetch.status()).isEqualTo(StepStatus.READY);
        assertThat(fetch.attempt()).isEqualTo(1);
        assertThat(fetch.attempts()).hasSize(1);
        assertThat(fetch.lastError()).contains("status 500");
    }

    @Test
    void aFailedDownloadWhileTheSourceIsUnreachableDefersWithoutUsingAnAttempt() throws Exception {
        PUBLISHER.stop();
        try {
            RunDetail run = await(launcher.start(WORKFLOW, "manual:one", "{}"),
                    d -> d.steps().getFirst().lastError() != null);

            StepView fetch = run.steps().getFirst();
            assertThat(run.run().status()).isEqualTo(RunStatus.RUNNING);
            assertThat(fetch.status()).isEqualTo(StepStatus.READY);
            assertThat(fetch.attempt()).isZero();
            assertThat(fetch.attempts()).isEmpty();
            assertThat(fetch.lastError()).contains("unreachable");
        } finally {
            PUBLISHER.restart();
        }
    }

    private RunDetail await(UUID runId, Predicate<RunDetail> condition) throws InterruptedException {
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (true) {
            RunDetail detail = runs.run(runId).orElseThrow();
            if (condition.test(detail)) {
                return detail;
            }
            assertThat(System.nanoTime()).as("still %s", detail).isLessThan(deadline);
            Thread.sleep(20);
        }
    }

    private String sha256(String source) {
        return jdbc.sql("select sha256 from marketdata.nav_file where source = ?")
                .param(source).query(String.class).single();
    }

    private static String payload(String source, String sha256, String from, String to) {
        return "{\"source\":\"" + source + "\",\"fileSha256\":\"" + sha256 + "\",\"fromDate\":\"" + from
                + "\",\"toDate\":\"" + to + "\",\"inserted\":3,\"held\":0}";
    }
}
