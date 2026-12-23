package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.output;
import static com.financeengine.engine.internal.run.EngineFixture.step;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepResult;
import com.financeengine.platform.trace.TraceContext;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@DatabaseTest
@ExtendWith(OutputCaptureExtension.class)
class StepCompletionIT {

    private static final NewEvent EVENT = new NewEvent("test.loaded", 1, "abc", "{\"rows\":2}");

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final List<String> seenTraceIds = new ArrayList<>();

    private StepResult firstResult;

    private EngineFixture engine;

    @BeforeEach
    void wire() {
        firstResult = new StepResult("{\"from\":\"first\"}", List.of(EVENT), this::write);
        engine = new EngineFixture(jdbc, transactions, workflow(
                step("first", context -> {
                    seenTraceIds.add(TraceContext.currentId().orElse("none"));
                    LoggerFactory.getLogger(getClass()).info("inside the handler");
                    return firstResult;
                }),
                step("second", context -> output("{}"))));
    }

    /** Stands for a module's table; marked so that it is told apart from the step's events. */
    private void write() {
        jdbc.sql("""
                insert into engine.outbox
                    (id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at,
                     available_at, attempts)
                values (?, 'test.written', 1, 'x', '{}', 'x', now(), now(), 0)
                """).param(UUID.randomUUID()).update();
    }

    private List<String> outboxTypes() {
        return jdbc.sql("select event_type from engine.outbox order by event_type").query(String.class).list();
    }

    @Test
    void appliesTheWritesTheEventsAndTheNextStep() {
        UUID runId = engine.launcher.start(FLOW, "a", "{}");

        engine.runNext();

        assertThat(engine.stepRow(runId, "first"))
                .containsEntry("status", "SUCCEEDED")
                .containsEntry("output", "{\"from\":\"first\"}")
                .containsEntry("lease_token", null)
                .containsEntry("lease_expires_at", null)
                .doesNotContainEntry("finished_at", null);
        assertThat(engine.stepRow(runId, "second"))
                .containsEntry("seq", 2)
                .containsEntry("status", "READY")
                .containsEntry("attempt", 0)
                .containsEntry("input", "{\"from\":\"first\"}");
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");
        assertThat(engine.attempts()).containsExactly("1 SUCCEEDED");
        assertThat(outboxTypes()).containsExactly("test.loaded", "test.written");
        assertThat(jdbc.sql("""
                select concat_ws(' ', event_version, aggregate_id, payload, trace_id, attempts)
                from engine.outbox where event_type = 'test.loaded' and published_at is null
                """).query(String.class).single())
                .isEqualTo("1 abc {\"rows\":2} " + engine.runRow(runId).get("trace_id") + " 0");
    }

    @Test
    void theLastStepFinishesTheRun() {
        UUID runId = engine.launcher.start(FLOW, "a", "{}");

        engine.runNext();
        engine.runNext();

        assertThat(engine.runRow(runId))
                .containsEntry("status", "SUCCEEDED")
                .doesNotContainEntry("finished_at", null);
        assertThat(engine.runNext()).isFalse();
    }

    @Test
    void failingWritesApplyNothing() {
        firstResult = new StepResult("{}", List.of(EVENT), () -> {
            write();
            throw new IllegalStateException("boom");
        });

        assertNothingApplied("1 FAILED java.lang.IllegalStateException: boom");
    }

    @Test
    void anEventThatCannotBeStoredUndoesTheWrites() {
        firstResult = new StepResult("{}", List.of(EVENT, new NewEvent(null, 1, "x", "{}")), this::write);

        assertNothingApplied("1 FAILED ");
    }

    @Test
    void writesThatSwallowADatabaseErrorApplyNothing() {
        firstResult = new StepResult("{}", List.of(), () -> {
            write();
            try {
                jdbc.sql("select 1 / 0").query().singleRow();
            } catch (RuntimeException ignored) {
                // The transaction is now unusable, although the writes return normally.
            }
        });

        assertNothingApplied("1 FAILED ");
    }

    @Test
    void aNextStepThatCannotBeCreatedUndoesTheCompletion() {
        UUID runId = engine.launcher.start(FLOW, "a", "{}");
        // Takes the next step's place, so that creating it breaks the unique key.
        firstResult = new StepResult("{}", List.of(EVENT), () -> {
            write();
            jdbc.sql("""
                    insert into engine.step_run
                        (id, run_id, step_name, seq, status, attempt, available_at, input, created_at)
                    values (?, ?, 'second', 2, 'READY', 0, now(), '{}', now())
                    """).params(UUID.randomUUID(), runId).update();
        });

        engine.runNext();

        assertUndone(runId, "1 FAILED ");
    }

    @Test
    void aRunThatCannotBeFinishedUndoesTheLastCompletion() {
        engine = new EngineFixture(jdbc, transactions, workflow(step("first", context -> firstResult)));
        UUID runId = engine.launcher.start(FLOW, "a", "{}");

        engine.whileRefusing("workflow_run", "finished_at is null", engine::runNext);

        assertUndone(runId, "1 FAILED ");
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");
    }

    private void assertNothingApplied(String attempt) {
        UUID runId = engine.launcher.start(FLOW, "a", "{}");

        engine.runNext();

        assertUndone(runId, attempt);
    }

    private void assertUndone(UUID runId, String attempt) {
        assertThat(outboxTypes()).isEmpty();
        assertThat(engine.count("step_run")).isEqualTo(1);
        assertThat(engine.stepRow(runId, "first"))
                .containsEntry("status", "READY")
                .containsEntry("output", null);
        assertThat(engine.attempts()).singleElement().asString().startsWith(attempt);
    }

    @Test
    void aStaleTokenChangesNothing() {
        UUID runId = engine.launcher.start(FLOW, "a", "{}");
        ClaimedStep slow = engine.claim();
        engine.release(slow);
        ClaimedStep current = engine.claim();

        assertThat(engine.completer.complete(slow, firstResult)).isFalse();
        assertThat(engine.completer.fail(slow, new IllegalStateException("late"))).isFalse();
        assertThat(engine.completer.fail(slow, new StepDeferredException("late", Duration.ZERO))).isFalse();

        assertThat(outboxTypes()).isEmpty();
        assertThat(engine.count("step_run")).isEqualTo(1);
        assertThat(engine.count("step_attempt")).isEqualTo(2);
        assertThat(engine.stepRow(runId, "first"))
                .containsEntry("status", "RUNNING")
                .containsEntry("attempt", 2)
                .containsEntry("lease_token", current.leaseToken())
                .containsEntry("last_error", null);
    }

    @Test
    void aStepIsCompletedOnlyOnce() {
        engine.launcher.start(FLOW, "a", "{}");
        ClaimedStep claimed = engine.claim();

        assertThat(engine.completer.complete(claimed, firstResult)).isTrue();
        assertThat(engine.completer.complete(claimed, firstResult)).isFalse();
        assertThat(engine.completer.fail(claimed, new IllegalStateException("late"))).isFalse();

        assertThat(outboxTypes()).containsExactly("test.loaded", "test.written");
        assertThat(engine.count("step_run")).isEqualTo(2);
    }

    @Test
    void stepCodeAndLogsCarryTheRunsTraceId(CapturedOutput output) {
        TraceContext.runWith("trace-of-the-run", () -> engine.launcher.start(FLOW, "a", "{}"));

        engine.runNext();

        assertThat(seenTraceIds).containsExactly("trace-of-the-run");
        assertThat(output.getOut().lines().filter(line -> line.contains("inside the handler")))
                .singleElement().asString().contains("[trace-of-the-run]");
        assertThat(output.getOut().lines().filter(line -> line.contains("StepCompleter")))
                .isNotEmpty()
                .allSatisfy(line -> assertThat(line).contains("[trace-of-the-run]"));
        assertThat(TraceContext.currentId()).isEmpty();
    }
}
