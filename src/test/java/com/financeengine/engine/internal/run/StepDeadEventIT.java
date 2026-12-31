package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.LEASE;
import static com.financeengine.engine.internal.run.EngineFixture.step;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** {@code engine.step-dead} is written exactly when a step dies, however it dies. */
@DatabaseTest
class StepDeadEventIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private EngineFixture engine;

    private UUID runId;

    @BeforeEach
    void wire() {
        engine = new EngineFixture(jdbc, transactions, workflow(step("fetch", context -> {
            throw new IllegalStateException("secret detail");
        })));
        runId = engine.launcher.start(FLOW, "a", "{}");
    }

    private List<String> events() {
        return jdbc.sql("""
                select concat_ws(' ', event_type, event_version, aggregate_id, payload, trace_id)
                from engine.outbox
                """).query(String.class).list();
    }

    private void assertOneEvent() {
        assertThat(events()).containsExactly("engine.step-dead 1 " + runId
                + " {\"runId\":\"" + runId + "\",\"stepName\":\"fetch\"} " + engine.runRow(runId).get("trace_id"));
    }

    @Test
    void aStepThatWillBeRetriedPublishesNothing() {
        engine.runNext();

        assertThat(events()).isEmpty();
    }

    @Test
    void theLastFailurePublishesOnceAndKeepsTheExceptionType() {
        for (int i = 0; i < 3; i++) {
            engine.runNext();
            engine.clock.advance(Duration.ofMinutes(5));
        }

        assertOneEvent();
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("exception_type", IllegalStateException.class.getName());
    }

    @Test
    void aLeaseThatExpiresForTheLastTimePublishes() {
        for (int i = 0; i < 3; i++) {
            assertThat(events()).isEmpty();
            engine.claim();
            engine.clock.advance(LEASE);
            engine.recovery.recoverExpired();
        }
        engine.recovery.recoverExpired();

        assertOneEvent();
    }

    @Test
    void aLostClaimPublishesNothing() {
        ClaimedStep claimed = engine.claim();
        engine.release(claimed);

        engine.completer.fail(claimed, new PermanentStepException("bad"));

        assertThat(events()).isEmpty();
    }

    @Test
    void aStepDoesNotDieWithoutItsEvent() {
        ClaimedStep claimed = engine.claim();

        engine.whileRefusing("outbox", "event_type <> 'engine.step-dead'", () ->
                assertThatThrownBy(() -> engine.completer.fail(claimed, new PermanentStepException("bad")))
                        .isInstanceOf(DataIntegrityViolationException.class));

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "RUNNING");
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");
    }
}
