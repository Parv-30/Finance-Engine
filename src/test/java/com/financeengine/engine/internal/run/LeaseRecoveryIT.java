package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.LEASE;
import static com.financeengine.engine.internal.run.EngineFixture.output;
import static com.financeengine.engine.internal.run.EngineFixture.step;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.spy;

import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class LeaseRecoveryIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private EngineFixture engine;

    private UUID runId;

    @BeforeEach
    void wire() {
        engine = new EngineFixture(jdbc, transactions, workflow(step("fetch", context -> output("{}"))));
        runId = engine.launcher.start(FLOW, "a", "{}");
    }

    @Test
    void anExpiredLeaseMakesTheStepDueAtOnceAndUsesUpTheAttempt() {
        ClaimedStep lost = engine.claim();
        engine.clock.advance(LEASE);

        assertThat(engine.recovery.recoverExpired()).isOne();

        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "READY")
                .containsEntry("attempt", 1)
                .containsEntry("lease_token", null)
                .containsEntry("lease_owner", null)
                .containsEntry("lease_expires_at", null);
        assertThat(engine.availableAt(runId, "fetch")).isEqualTo(engine.clock.instant());
        assertThat(engine.attempts()).singleElement().asString().startsWith("1 LEASE_EXPIRED");
        assertThat(engine.runRow(runId)).containsEntry("status", "RUNNING");

        assertThat(engine.completer.complete(lost, output("{}"))).isFalse();
        assertThat(engine.runNext()).isTrue();
        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "SUCCEEDED").containsEntry("attempt", 2);
    }

    @Test
    void aLeaseThatStillHoldsIsLeft() {
        engine.claim();
        engine.clock.advance(LEASE.minusSeconds(1));

        assertThat(engine.recovery.recoverExpired()).isZero();

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "RUNNING");
    }

    @Test
    void aLeaseRenewedAfterThePassFoundItExpiredIsLeft() {
        engine.clock.advance(Duration.ofSeconds(1));
        UUID other = engine.launcher.start(FLOW, "b", "{}");
        ClaimedStep first = engine.claim();
        engine.clock.advance(Duration.ofSeconds(1));
        ClaimedStep second = engine.claim();
        engine.clock.advance(LEASE);
        StepCompleter completer = spy(engine.completer);
        // By now the pass has listed both; the second's heartbeat arrives before its turn.
        doAnswer(call -> {
            assertThat(engine.claimer.extendLease(second, LEASE)).isTrue();
            return call.callRealMethod();
        }).when(completer).expire(argThat(step -> step.stepRunId().equals(first.stepRunId())));

        int recovered = new LeaseRecovery(completer, jdbc, transactions, engine.clock).recoverExpired();

        assertThat(recovered).isOne();
        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "READY");
        assertThat(engine.stepRow(other, "fetch"))
                .containsEntry("status", "RUNNING")
                .containsEntry("lease_token", second.leaseToken());
    }

    @Test
    void theLastAttemptLostKillsTheStepAndFailsTheRun() {
        for (int i = 0; i < 3; i++) {
            engine.claim();
            engine.clock.advance(LEASE);
            engine.recovery.recoverExpired();
        }

        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "DEAD")
                .doesNotContainEntry("finished_at", null);
        assertThat(engine.runRow(runId))
                .containsEntry("status", "FAILED")
                .doesNotContainEntry("finished_at", null);
    }

    @Test
    void aLostStepOfAnUnregisteredVersionDies() {
        engine.claim();
        engine.clock.advance(LEASE);
        EngineFixture upgraded = new EngineFixture(jdbc, transactions,
                workflow(2, step("fetch", context -> output("{}"))));
        upgraded.clock.advance(LEASE);

        assertThat(upgraded.recovery.recoverExpired()).isOne();

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "DEAD");
        assertThat((String) engine.stepRow(runId, "fetch").get("last_error")).contains("not registered");
    }

    @Test
    void aStepWhoseRowIsLockedIsSkippedWithoutWaiting() {
        engine.claim();
        engine.clock.advance(LEASE);

        try (var thread = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.sql("select id from engine.step_run for update").query().singleRow();
                Future<Integer> pass = thread.submit(engine.recovery::recoverExpired);
                assertThat(pass).succeedsWithin(5, TimeUnit.SECONDS).isEqualTo(0);
            });
        }
    }

    @Test
    void oneStepThatCannotBeRecoveredDoesNotHoldBackTheOthers() {
        engine.clock.advance(Duration.ofSeconds(1));
        UUID other = engine.launcher.start(FLOW, "b", "{}");
        ClaimedStep first = engine.claim();
        engine.claim();
        engine.clock.advance(LEASE);

        engine.whileRefusing("step_run", "run_id <> '" + first.runId() + "' or status = 'RUNNING'",
                () -> assertThat(engine.recovery.recoverExpired()).isOne());

        assertThat(engine.stepRow(runId, "fetch")).containsEntry("status", "RUNNING");
        assertThat(engine.stepRow(other, "fetch")).containsEntry("status", "READY");
    }

    @Test
    void concurrentPassesRecoverEachStepOnce() throws Exception {
        for (int i = 1; i < 20; i++) {
            engine.launcher.start(FLOW, "key-" + i, "{}");
        }
        for (int i = 0; i < 20; i++) {
            engine.claim();
        }
        engine.clock.advance(LEASE);
        CyclicBarrier start = new CyclicBarrier(4);
        int recovered = 0;
        try (var threads = Executors.newFixedThreadPool(4)) {
            List<Future<Integer>> passes = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                passes.add(threads.submit(() -> {
                    start.await();
                    return engine.recovery.recoverExpired();
                }));
            }
            for (Future<Integer> pass : passes) {
                recovered += pass.get();
            }
        }

        assertThat(recovered).isEqualTo(20);
        assertThat(engine.attempts()).hasSize(20)
                .allSatisfy(attempt -> assertThat(attempt).startsWith("1 LEASE_EXPIRED"));
    }
}
