package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.output;
import static com.financeengine.engine.internal.run.EngineFixture.step;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@DatabaseTest
class StepFailureIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private StepHandler behaviour;

    private EngineFixture engine;

    private UUID runId;

    @BeforeEach
    void wire() {
        engine = new EngineFixture(jdbc, transactions,
                workflow(step("fetch", context -> behaviour.execute(context))));
        runId = engine.launcher.start(FLOW, "a", "{}");
    }

    private void failWith(Exception failure) {
        behaviour = context -> {
            throw failure;
        };
    }

    private void assertDead() {
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "DEAD")
                .containsEntry("lease_token", null)
                .doesNotContainEntry("finished_at", null);
        assertThat(engine.runRow(runId))
                .containsEntry("status", "FAILED")
                .doesNotContainEntry("finished_at", null);
    }

    @Test
    void retriesWithBackoffThenDiesWhenAttemptsAreUsedUp() {
        failWith(new IllegalStateException("down"));

        engine.runNext();
        assertThat(engine.availableAt(runId, "fetch")).isEqualTo(EngineFixture.START.plusSeconds(60));
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "READY")
                .containsEntry("attempt", 1)
                .containsEntry("lease_token", null)
                .containsEntry("last_error", "java.lang.IllegalStateException: down");
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");

        engine.clock.advance(Duration.ofSeconds(59));
        assertThat(engine.runNext()).isFalse();
        engine.clock.advance(Duration.ofSeconds(1));
        engine.runNext();
        assertThat(engine.availableAt(runId, "fetch")).isEqualTo(engine.clock.instant().plusSeconds(180));

        engine.clock.advance(Duration.ofSeconds(180));
        engine.runNext();

        assertDead();
        assertThat(engine.attempts()).containsExactly(
                "1 FAILED java.lang.IllegalStateException: down",
                "2 FAILED java.lang.IllegalStateException: down",
                "3 FAILED java.lang.IllegalStateException: down");
        engine.clock.advance(Duration.ofDays(1));
        assertThat(engine.runNext()).isFalse();
    }

    @Test
    void aPermanentFailureDiesAtOnce() {
        failWith(new PermanentStepException("bad header"));

        engine.runNext();

        assertDead();
        assertThat(engine.attempts())
                .containsExactly("1 FAILED com.financeengine.engine.api.PermanentStepException: bad header");
    }

    @Test
    void aStepDoesNotDieWithoutItsRunFailing() {
        ClaimedStep claimed = engine.claim();

        engine.whileRefusing("workflow_run", "finished_at is null", () ->
                assertThatThrownBy(() -> engine.completer.fail(claimed, new PermanentStepException("bad")))
                        .isInstanceOf(DataIntegrityViolationException.class));

        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "RUNNING")
                .containsEntry("lease_token", claimed.leaseToken())
                .containsEntry("last_error", null);
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");
        assertThat(engine.attempts()).containsExactly("1");
    }

    @Test
    void aFailureThatCannotBeRecordedIsNotLost() {
        IllegalStateException failure = new IllegalStateException("down");
        failWith(failure);

        engine.whileRefusing("step_attempt", "outcome is null", () ->
                assertThatThrownBy(engine::runNext)
                        .isInstanceOf(DataIntegrityViolationException.class)
                        .hasSuppressedException(failure));
    }

    @Test
    void anErrorThatCannotBeRecordedIsStillThrown() {
        AssertionError failure = new AssertionError("broken");
        behaviour = context -> {
            throw failure;
        };

        engine.whileRefusing("step_attempt", "outcome is null", () ->
                assertThatThrownBy(engine::runNext).isSameAs(failure));

        assertThat(failure.getSuppressed()).singleElement()
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void anErrorIsRecordedAndStillThrown() {
        behaviour = context -> {
            throw new AssertionError("broken");
        };

        assertThatThrownBy(engine::runNext).isInstanceOf(AssertionError.class);

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "READY");
        assertThat(engine.attempts()).containsExactly("1 FAILED java.lang.AssertionError: broken");
    }

    /** Neither a timeout nor a shutdown: the handler's own failure. */
    @Test
    void aHandlersOwnInterruptIsAFailureAndDoesNotReachTheWorker() {
        behaviour = context -> {
            Thread.currentThread().interrupt();
            throw new InterruptedException("stop");
        };

        engine.runNext();

        assertThat(Thread.currentThread().isInterrupted()).isFalse();
        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "READY");
        assertThat(engine.attempts()).containsExactly("1 FAILED java.lang.InterruptedException: stop");
    }

    @Test
    void aStoredErrorHasNoNulAndAtMost2000Characters() {
        failWith(new PermanentStepException("a\0b" + "x".repeat(5000)));

        engine.runNext();

        assertDead();
        assertThat((String) engine.stepRow(runId, "fetch").get("last_error"))
                .hasSize(2000)
                .contains("abxxx")
                .doesNotContain("\0");
    }

    @Test
    void aCutErrorDoesNotSplitACharacter() {
        String prefix = "com.financeengine.engine.api.PermanentStepException: ";
        failWith(new PermanentStepException("x".repeat(1999 - prefix.length()) + "\uD83D\uDE00"));

        engine.runNext();

        assertThat((String) engine.stepRow(runId, "fetch").get("last_error")).hasSize(1999).endsWith("x");
    }

    @Test
    void aDeferralWaitsItsDelayAndUsesNoAttemptHoweverOftenItRepeats() {
        failWith(new StepDeferredException("offline", Duration.ofMinutes(5)));

        for (int i = 0; i < 10; i++) {
            assertThat(engine.runNext()).isTrue();
            assertThat(engine.availableAt(runId, "fetch"))
                    .isEqualTo(engine.clock.instant().plus(Duration.ofMinutes(5)));
            engine.clock.advance(Duration.ofMinutes(5).minusSeconds(1));
            assertThat(engine.runNext()).isFalse();
            engine.clock.advance(Duration.ofSeconds(1));
        }

        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "READY")
                .containsEntry("attempt", 0)
                .containsEntry("lease_token", null)
                .containsEntry("last_error", "offline");
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");
        assertThat(engine.attempts()).isEmpty();

        behaviour = context -> output("{}");
        engine.runNext();
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("attempt", 1)
                .containsEntry("last_error", null);
    }

    @Test
    void aDeferralKeepsTheAttemptsAlreadyUsed() {
        failWith(new IllegalStateException("down"));
        engine.runNext();
        engine.clock.advance(Duration.ofMinutes(1));
        failWith(new StepDeferredException("offline", Duration.ofMinutes(5)));

        engine.runNext();

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("attempt", 1);
        assertThat(engine.attempts()).containsExactly("1 FAILED java.lang.IllegalStateException: down");
    }

    @Test
    void aDeferralWithNoUsableDelayWaitsAMinute() {
        for (Duration delay : new Duration[] {null, Duration.ofSeconds(-5), Duration.ZERO}) {
            failWith(new StepDeferredException(null, delay));

            engine.runNext();

            assertThat(engine.availableAt(runId, "fetch")).isEqualTo(engine.clock.instant().plusSeconds(60));
            engine.clock.advance(Duration.ofMinutes(1));
        }
    }

    @Test
    void anEndlessDeferralIsLimitedToAYear() {
        failWith(new StepDeferredException("never", Duration.ofSeconds(Long.MAX_VALUE)));

        engine.runNext();

        assertThat(engine.availableAt(runId, "fetch"))
                .isEqualTo(EngineFixture.START.plus(Duration.ofDays(365)));
    }

    @Test
    void aRunOfAVersionThatIsNoLongerRegisteredDies() {
        behaviour = context -> output("{}");
        EngineFixture upgraded = new EngineFixture(jdbc, transactions,
                workflow(2, step("fetch", context -> output("{}"))));

        upgraded.runNext();

        assertDead();
        assertThat((String) engine.stepRow(runId, "fetch").get("last_error"))
                .contains("test.flow version 1", "fetch", "not registered");
    }

    @Test
    void aStepThatIsNoLongerInItsVersionDies() {
        EngineFixture renamed = new EngineFixture(jdbc, transactions,
                workflow(step("download", context -> output("{}"))));

        renamed.runNext();

        assertDead();
    }
}
