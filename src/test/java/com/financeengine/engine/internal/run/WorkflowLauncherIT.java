package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.output;
import static com.financeengine.engine.internal.run.EngineFixture.step;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.UnknownWorkflowException;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.platform.trace.TraceContext;
import com.financeengine.support.DatabaseTest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@DatabaseTest
class WorkflowLauncherIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private WorkflowLauncher applicationLauncher;

    private EngineFixture engine;

    @BeforeEach
    void wire() {
        engine = new EngineFixture(jdbc, transactions,
                workflow(1, step("old", context -> output("{}"))),
                workflow(2, step("first", context -> output("{}")), step("second", context -> output("{}"))));
    }

    @Test
    void createsARunningRunOfTheLatestVersionWithItsFirstStep() {
        UUID runId = engine.launcher.start(FLOW, "key", "{ \"a\":1 }");

        assertThat(engine.runRow(runId))
                .containsEntry("workflow_version", 2)
                .containsEntry("status", "RUNNING")
                .containsEntry("input", "{ \"a\":1 }")
                .containsEntry("finished_at", null);
        assertThat(engine.stepRow(runId, "first"))
                .containsEntry("seq", 1)
                .containsEntry("status", "READY")
                .containsEntry("attempt", 0)
                .containsEntry("input", "{ \"a\":1 }");
        assertThat(engine.availableAt(runId, "first")).isEqualTo(EngineFixture.START);
        assertThat(engine.count("step_run")).isEqualTo(1);
    }

    @Test
    void theSameNameAndKeyGiveTheSameRun() {
        UUID first = engine.launcher.start(FLOW, "key", "{\"n\":1}");
        UUID again = engine.launcher.start(FLOW, "key", "{\"n\":2}");

        assertThat(again).isEqualTo(first);
        assertThat(engine.launcher.start(FLOW, "other", "{}")).isNotEqualTo(first);
        assertThat(engine.count("workflow_run")).isEqualTo(2);
        assertThat(engine.count("step_run")).isEqualTo(2);
        assertThat(engine.runRow(first)).containsEntry("input", "{\"n\":1}");
    }

    @Test
    void concurrentStartsCreateOneRun() throws Exception {
        List<UUID> ids = new ArrayList<>();
        try (var threads = Executors.newFixedThreadPool(4)) {
            List<Future<UUID>> started = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                String key = "key-" + i / 4;
                started.add(threads.submit(() -> engine.launcher.start(FLOW, key, "{}")));
            }
            for (Future<UUID> future : started) {
                ids.add(future.get());
            }
        }

        assertThat(new HashSet<>(ids)).hasSize(10);
        assertThat(engine.count("workflow_run")).isEqualTo(10);
        assertThat(engine.count("step_run")).isEqualTo(10);
    }

    @Test
    void aRunIsNotKeptWithoutItsFirstStep() {
        // PostgreSQL text rejects NUL, so the step cannot be stored although the run can.
        EngineFixture broken = new EngineFixture(jdbc, transactions,
                workflow(step("first\0", context -> output("{}"))));

        assertThatThrownBy(() -> broken.launcher.start(FLOW, "key", "{}"))
                .isInstanceOf(DataAccessException.class);

        assertThat(engine.count("workflow_run")).isZero();
    }

    @Test
    void theRunTakesTheCallersTraceIdOrANewOne() {
        TraceContext.runWith("request-trace", () -> engine.launcher.start(FLOW, "manual", "{}"));
        UUID scheduled = engine.launcher.start(FLOW, "scheduled", "{}");

        assertThat(jdbc.sql("select trace_id from engine.workflow_run where run_key = 'manual'")
                .query(String.class).single()).isEqualTo("request-trace");
        assertThat((String) engine.runRow(scheduled).get("trace_id")).matches("[0-9a-f]{32}");
    }

    @Test
    void anUnknownWorkflowIsRefused() {
        assertThatThrownBy(() -> applicationLauncher.start("test.nothing", "key", "{}"))
                .isInstanceOf(UnknownWorkflowException.class);
        assertThat(engine.count("workflow_run")).isZero();
    }
}
