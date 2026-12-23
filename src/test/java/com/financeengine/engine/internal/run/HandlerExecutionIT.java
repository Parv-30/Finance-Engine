package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.RETRY;
import static com.financeengine.engine.internal.run.EngineFixture.TERMS;
import static com.financeengine.engine.internal.run.EngineFixture.output;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.platform.trace.TraceContext;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

/** The handler's own thread: step timeout, heartbeat and shutdown. */
@DatabaseTest
class HandlerExecutionIT {

    private static final Duration SHORT = Duration.ofMillis(300);

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final CountDownLatch interrupted = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final CountDownLatch returned = new CountDownLatch(1);

    private StepHandler behaviour;

    private EngineFixture engine;

    private UUID runId;

    private void start(Duration timeout) {
        engine = new EngineFixture(jdbc, transactions, workflow(
                new StepDefinition("fetch", context -> behaviour.execute(context), RETRY, timeout)));
        runId = engine.launcher.start(FLOW, "a", "{}");
    }

    @BeforeEach
    void succeedByDefault() {
        behaviour = context -> output("{}");
    }

    /** Waits for the interrupt, then returns a result as though nothing had happened. */
    private StepHandler swallowingTheInterrupt() {
        return context -> {
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interrupted.countDown();
            }
            return output("{\"late\":true}");
        };
    }

    @Test
    void theHandlerRunsOnItsOwnVirtualThread() {
        AtomicReference<Thread> thread = new AtomicReference<>();
        behaviour = context -> {
            thread.set(Thread.currentThread());
            return output("{}");
        };
        start(Duration.ofMinutes(1));

        engine.runNext();

        assertThat(thread.get().isVirtual()).isTrue();
        assertThat(thread.get()).isNotSameAs(Thread.currentThread());
    }

    @Test
    void aStepOverItsTimeoutIsInterruptedAndRecordedAsTimedOut() throws Exception {
        behaviour = swallowingTheInterrupt();
        start(SHORT);

        engine.runNext();

        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "READY")
                .containsEntry("output", null)
                .containsEntry("lease_token", null)
                .containsEntry("last_error", "Timed out after PT0.3S");
        assertThat(engine.attempts()).containsExactly("1 TIMED_OUT Timed out after PT0.3S");
        assertThat(engine.availableAt(runId, "fetch")).isEqualTo(EngineFixture.START.plusSeconds(60));
    }

    @Test
    void aTimeoutOnTheLastAttemptKillsTheStep() {
        behaviour = swallowingTheInterrupt();
        start(SHORT);

        for (int i = 0; i < 3; i++) {
            engine.runNext();
            engine.clock.advance(Duration.ofMinutes(5));
        }

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "DEAD");
        assertThat(engine.runRow(runId)).containsEntry("status", "FAILED");
    }

    @Test
    // On its own thread, so that an engine that waits for the handler fails instead of hanging.
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void anAbandonedThreadThatIgnoresTheInterruptChangesNothing() throws Exception {
        behaviour = context -> {
            while (release.getCount() > 0) {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    interrupted.countDown();
                }
            }
            returned.countDown();
            return output("{\"late\":true}");
        };
        start(SHORT);

        engine.runNext();

        assertThat(returned.getCount()).isOne();
        release.countDown();
        assertThat(returned.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "READY").containsEntry("output", null);
        assertThat(engine.count("step_run")).isEqualTo(1);
    }

    @Test
    @Timeout(30)
    void aHeartbeatThatFindsTheLeaseLostEndsTheWaitAndRecordsNothing() throws Exception {
        UUID anothersToken = UUID.randomUUID();
        behaviour = context -> {
            jdbc.sql("update engine.step_run set lease_token = ?").param(anothersToken).update();
            try {
                new CountDownLatch(1).await(5, TimeUnit.SECONDS);
                return output("{}");
            } catch (InterruptedException e) {
                interrupted.countDown();
                throw e;
            }
        };
        start(Duration.ofMinutes(1));

        engine.runNext();

        assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "RUNNING")
                .containsEntry("lease_token", anothersToken)
                .containsEntry("last_error", null);
        assertThat(engine.attempts()).containsExactly("1");
    }

    @Test
    @Timeout(30)
    void aHandlerThatEndsAfterItsTimeoutDuringASlowHeartbeatHasTimedOut() {
        StepHandler returnsLate = context -> {
            Thread.sleep(SHORT.toMillis() + 100);
            return output("{}");
        };
        StepHandler throwsLate = context -> {
            Thread.sleep(SHORT.toMillis() + 100);
            throw new IllegalStateException("late");
        };
        BooleanSupplier slowHeartbeat = () -> {
            try {
                Thread.sleep(SHORT.toMillis() * 3);
            } catch (InterruptedException e) {
                throw new AssertionError(e);
            }
            return true;
        };
        ClaimedStep claimed = new ClaimedStep(UUID.randomUUID(), UUID.randomUUID(), FLOW, 1, "fetch", 1, 1,
                "{}", "trace", UUID.randomUUID());

        for (StepHandler late : List.of(returnsLate, throwsLate)) {
            assertThat(HandlerExecution.run(claimed, new StepDefinition("fetch", late, RETRY, SHORT),
                    Duration.ofMillis(50), slowHeartbeat, new ShutdownSignal()))
                    .isInstanceOf(HandlerExecution.TimedOut.class);
        }
    }

    @Test
    void theHeartbeatKeepsALongStepFromBeingRecovered() {
        behaviour = context -> {
            // Twice 20 seconds is past the 30 second lease that the claim gave.
            for (int i = 0; i < 2; i++) {
                engine.clock.advance(Duration.ofSeconds(20));
                awaitLease(engine.clock.instant().plus(TERMS.duration()));
                assertThat(engine.recovery.recoverExpired()).isZero();
            }
            return output("{}");
        };
        start(Duration.ofMinutes(1));

        engine.runNext();

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "SUCCEEDED");
        assertThat(engine.attempts()).containsExactly("1 SUCCEEDED");
    }

    private void awaitLease(Instant expected) throws InterruptedException {
        for (int i = 0; i < 500 && !engine.leaseExpiresAt(runId).equals(expected); i++) {
            Thread.sleep(10);
        }
        assertThat(engine.leaseExpiresAt(runId)).isEqualTo(expected);
    }

    @Test
    void theHeartbeatExtendsNothingOnceTheLeaseIsAnothersOrTheStepIsDone() {
        start(Duration.ofMinutes(1));
        ClaimedStep slow = engine.claim();
        engine.release(slow);
        ClaimedStep current = engine.claim();
        engine.clock.advance(Duration.ofSeconds(10));

        assertThat(engine.claimer.extendLease(slow, TERMS.duration())).isFalse();
        assertThat(engine.leaseExpiresAt(runId)).isEqualTo(EngineFixture.START.plus(TERMS.duration()));
        assertThat(engine.claimer.extendLease(current, TERMS.duration())).isTrue();
        assertThat(engine.leaseExpiresAt(runId)).isEqualTo(engine.clock.instant().plus(TERMS.duration()));

        engine.completer.complete(current, output("{}"));
        assertThat(engine.claimer.extendLease(current, TERMS.duration())).isFalse();
    }

    @Test
    void aFailedHeartbeatDoesNotEndTheStep() {
        behaviour = context -> {
            engine.clock.advance(Duration.ofSeconds(20));
            Thread.sleep(300);
            return output("{}");
        };
        start(Duration.ofMinutes(1));

        // Refuses every later expiry than the claim's.
        engine.whileRefusing("step_run", "lease_expires_at <= '2026-12-23T10:00:30Z'", engine::runNext);

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "SUCCEEDED");
    }

    @Test
    void shutdownLeavesAnInterruptedStepToLeaseExpiry() throws Exception {
        CountDownLatch running = new CountDownLatch(1);
        behaviour = context -> {
            running.countDown();
            try {
                new CountDownLatch(1).await(10, TimeUnit.SECONDS);
                return output("{}");
            } catch (InterruptedException e) {
                interrupted.countDown();
                throw e;
            }
        };
        start(Duration.ofMinutes(1));
        Thread worker = Thread.ofPlatform().start(engine::runNext);
        assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();

        engine.shutdown.abandonRunning();

        worker.join(5000);
        assertThat(worker.isAlive()).isFalse();
        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        assertLeftToLeaseExpiry();
    }

    @Test
    void aStepClaimedAfterShutdownGaveUpIsNotRun() {
        behaviour = context -> {
            throw new AssertionError("must not run");
        };
        start(Duration.ofMinutes(1));
        engine.shutdown.abandonRunning();

        engine.runNext();

        assertLeftToLeaseExpiry();
    }

    @Test
    void anInterruptedWorkerLeavesTheStepToLeaseExpiryAndStaysInterrupted() {
        behaviour = swallowingTheInterrupt();
        start(Duration.ofMinutes(1));
        Thread.currentThread().interrupt();
        AtomicReference<Boolean> stillInterrupted = new AtomicReference<>();

        // The claim needs a connection, which an interrupted thread is refused.
        ClaimedStep claimed = claimUninterrupted();
        engine.runner.run(claimed, TERMS, engine.shutdown);
        stillInterrupted.set(Thread.interrupted());

        assertThat(stillInterrupted.get()).isTrue();
        assertLeftToLeaseExpiry();
    }

    private ClaimedStep claimUninterrupted() {
        boolean was = Thread.interrupted();
        ClaimedStep claimed = engine.claim();
        if (was) {
            Thread.currentThread().interrupt();
        }
        return claimed;
    }

    private void assertLeftToLeaseExpiry() {
        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "RUNNING")
                .containsEntry("attempt", 1)
                .containsEntry("last_error", null);
        assertThat(engine.attempts()).containsExactly("1");
        engine.clock.advance(TERMS.duration());
        assertThat(engine.recovery.recoverExpired()).isOne();
        assertThat(engine.attempts()).singleElement().asString().startsWith("1 LEASE_EXPIRED");
    }

    @Test
    void theHandlerThreadCarriesTheRunsTraceId() {
        AtomicReference<String> seen = new AtomicReference<>();
        behaviour = context -> {
            seen.set(TraceContext.currentId().orElse("none"));
            return output("{}");
        };
        engine = new EngineFixture(jdbc, transactions,
                workflow(EngineFixture.step("fetch", context -> behaviour.execute(context))));
        TraceContext.runWith("trace-of-the-run", () -> engine.launcher.start(FLOW, "a", "{}"));

        engine.runNext();

        assertThat(seen.get()).isEqualTo("trace-of-the-run");
    }
}
