package com.financeengine.engine.internal.run;

import static com.financeengine.engine.internal.run.EngineFixture.FLOW;
import static com.financeengine.engine.internal.run.EngineFixture.LEASE;
import static com.financeengine.engine.internal.run.EngineFixture.output;
import static com.financeengine.engine.internal.run.EngineFixture.step;
import static com.financeengine.engine.internal.run.EngineFixture.workflow;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.StepContext;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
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
class StepClaimIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final List<StepContext> executed = new ArrayList<>();

    private EngineFixture engine;

    @BeforeEach
    void wire() {
        engine = new EngineFixture(jdbc, transactions, workflow(step("fetch", context -> {
            executed.add(context);
            return output("{}");
        })));
    }

    @Test
    void oneCallClaimsAndRunsOneStep() {
        UUID first = engine.launcher.start(FLOW, "a", "{\"n\":1}");
        engine.clock.advance(Duration.ofSeconds(1));
        UUID second = engine.launcher.start(FLOW, "b", "{}");

        assertThat(engine.runNext()).isTrue();

        assertThat(executed).containsExactly(
                new StepContext(first, "fetch", 1, first + ":fetch", "{\"n\":1}"));
        assertThat(engine.stepRow(second, "fetch")).containsEntry("status", "READY");
        assertThat(engine.runNext()).isTrue();
        assertThat(engine.runNext()).isFalse();
        assertThat(executed).hasSize(2);
    }

    @Test
    void claimingLeasesTheStepAndRecordsTheAttempt() {
        UUID runId = engine.launcher.start(FLOW, "a", "{}");

        ClaimedStep claimed = engine.claim();

        assertThat(engine.stepRow(runId, "fetch"))
                .containsEntry("status", "RUNNING")
                .containsEntry("attempt", 1)
                .containsEntry("lease_owner", "worker-1")
                .containsEntry("lease_token", claimed.leaseToken());
        assertThat(jdbc.sql("select lease_expires_at from engine.step_run")
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class).toInstant())
                .single()).isEqualTo(EngineFixture.START.plus(LEASE));
        assertThat(jdbc.sql("""
                select worker_id from engine.step_attempt
                where lease_token = ? and attempt = 1 and finished_at is null and outcome is null
                """).param(claimed.leaseToken()).query(String.class).list()).containsExactly("worker-1");
    }

    @Test
    void aStepThatIsNotDueIsLeft() {
        engine.launcher.start(FLOW, "a", "{}");
        engine.clock.advance(Duration.ofSeconds(-1));

        assertThat(engine.claimer.claim("worker-1", LEASE)).isEmpty();
    }

    @Test
    void aLockedStepIsSkippedWithoutWaiting() {
        UUID oldest = engine.launcher.start(FLOW, "a", "{}");
        engine.clock.advance(Duration.ofSeconds(1));
        UUID next = engine.launcher.start(FLOW, "b", "{}");

        try (var thread = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.sql("select id from engine.step_run where run_id = ? for update")
                        .param(oldest).query().singleRow();
                Future<Optional<ClaimedStep>> claim =
                        thread.submit(() -> engine.claimer.claim("worker-2", LEASE));
                assertThat(claim).succeedsWithin(5, TimeUnit.SECONDS)
                        .satisfies(found -> assertThat(found).map(ClaimedStep::runId).contains(next));
            });
        }
    }

    @Test
    void concurrentClaimsNeverGetTheSameStep() throws Exception {
        int steps = 40;
        for (int i = 0; i < steps; i++) {
            engine.launcher.start(FLOW, "key-" + i, "{}");
        }
        int workers = 4;
        CyclicBarrier start = new CyclicBarrier(workers);
        List<UUID> claimed = new ArrayList<>();
        try (var threads = Executors.newFixedThreadPool(workers)) {
            List<Future<List<UUID>>> results = new ArrayList<>();
            for (int i = 0; i < workers; i++) {
                String workerId = "worker-" + i;
                results.add(threads.submit(() -> {
                    start.await();
                    List<UUID> mine = new ArrayList<>();
                    Optional<ClaimedStep> next;
                    while ((next = engine.claimer.claim(workerId, LEASE)).isPresent()) {
                        mine.add(next.get().stepRunId());
                    }
                    return mine;
                }));
            }
            for (Future<List<UUID>> result : results) {
                claimed.addAll(result.get());
            }
        }

        assertThat(claimed).hasSize(steps).doesNotHaveDuplicates();
        assertThat(engine.count("step_attempt")).isEqualTo(steps);
        assertThat(jdbc.sql("select count(*) from engine.step_run where attempt = 1")
                .query(Integer.class).single()).isEqualTo(steps);
    }
}
