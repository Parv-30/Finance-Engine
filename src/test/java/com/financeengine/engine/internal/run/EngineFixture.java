package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** The engine's classes wired by hand, with made-up workflows and a clock the test moves. */
class EngineFixture {

    static final Instant START = Instant.parse("2026-12-23T10:00:00Z");
    static final Duration LEASE = Duration.ofSeconds(30);
    static final LeaseTerms TERMS = new LeaseTerms(LEASE, Duration.ofMillis(50));
    static final RetryPolicy RETRY = new RetryPolicy(3, Duration.ofMinutes(1), 3.0, Duration.ofMinutes(5));
    static final String FLOW = "test.flow";

    static final class MovableClock extends Clock {

        private volatile Instant now = START;

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    final MovableClock clock = new MovableClock();
    final JdbcClient jdbc;
    final JdbcWorkflowLauncher launcher;
    final StepClaimer claimer;
    final StepCompleter completer;
    final StepRunner runner;
    final LeaseRecovery recovery;
    final ShutdownSignal shutdown = new ShutdownSignal();

    EngineFixture(JdbcClient jdbc, PlatformTransactionManager transactions, WorkflowDefinition... workflows) {
        this.jdbc = jdbc;
        WorkflowRegistry registry = new WorkflowRegistry(Arrays.asList(workflows));
        launcher = new JdbcWorkflowLauncher(registry, jdbc, transactions, clock);
        claimer = new StepClaimer(jdbc, transactions, clock);
        completer = new StepCompleter(registry, jdbc, transactions, clock);
        runner = new StepRunner(registry, claimer, completer);
        recovery = new LeaseRecovery(completer, jdbc, transactions, clock);
    }

    static WorkflowDefinition workflow(StepDefinition... steps) {
        return workflow(1, steps);
    }

    static WorkflowDefinition workflow(int version, StepDefinition... steps) {
        return new WorkflowDefinition(FLOW, version, List.of(steps), Optional.empty(), false);
    }

    static StepDefinition step(String name, StepHandler handler) {
        return new StepDefinition(name, handler, RETRY, Duration.ofMinutes(1));
    }

    static StepResult output(String json) {
        return new StepResult(json, List.of(), () -> { });
    }

    boolean runNext() {
        return runner.runNextStep("worker-1", TERMS, shutdown);
    }

    ClaimedStep claim() {
        return claimer.claim("worker-1", LEASE).orElseThrow();
    }

    /** What recovery does with an expired lease: the step becomes claimable again. */
    void release(ClaimedStep step) {
        jdbc.sql("update engine.step_run set status = 'READY', lease_token = null where id = ?")
                .param(step.stepRunId())
                .update();
    }

    Instant leaseExpiresAt(UUID runId) {
        return jdbc.sql("select lease_expires_at from engine.step_run where run_id = ? and status = 'RUNNING'")
                .param(runId)
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class).toInstant())
                .single();
    }

    Map<String, Object> stepRow(UUID runId, String stepName) {
        return jdbc.sql("select * from engine.step_run where run_id = ? and step_name = ?")
                .params(runId, stepName)
                .query()
                .singleRow();
    }

    Map<String, Object> runRow(UUID runId) {
        return jdbc.sql("select * from engine.workflow_run where id = ?").param(runId).query().singleRow();
    }

    Instant availableAt(UUID runId, String stepName) {
        return jdbc.sql("select available_at from engine.step_run where run_id = ? and step_name = ?")
                .params(runId, stepName)
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class).toInstant())
                .single();
    }

    /** "attempt outcome error" of each attempt, oldest first. */
    List<String> attempts() {
        return new ArrayList<>(jdbc.sql("""
                select concat_ws(' ', attempt, outcome, error) from engine.step_attempt
                order by started_at, attempt
                """).query(String.class).list());
    }

    /** Makes the database refuse every row that does not meet the condition while the block runs. */
    void whileRefusing(String table, String condition, Runnable block) {
        jdbc.sql("alter table engine." + table + " add constraint refused_by_test check (" + condition + ")")
                .update();
        try {
            block.run();
        } finally {
            jdbc.sql("alter table engine." + table + " drop constraint refused_by_test").update();
        }
    }

    int count(String table) {
        return jdbc.sql("select count(*) from engine." + table).query(Integer.class).single();
    }
}
