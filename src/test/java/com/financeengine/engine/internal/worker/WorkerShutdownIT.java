package com.financeengine.engine.internal.worker;

import static com.financeengine.engine.internal.worker.WorkerState.outcomes;
import static com.financeengine.engine.internal.worker.WorkerState.stepStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.config.EngineProperties;
import com.financeengine.engine.internal.config.LeaseProperties;
import com.financeengine.engine.internal.config.WorkerProperties;
import com.financeengine.engine.internal.run.LeaseRecovery;
import com.financeengine.engine.internal.run.StepRunner;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
@Import(WorkflowsForWorkerTests.class)
class WorkerShutdownIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private StepRunner runner;

    @Autowired
    private LeaseRecovery recovery;

    @Autowired
    private WorkflowsForWorkerTests.Behaviour behaviour;

    private final CountDownLatch running = new CountDownLatch(1);
    private final CountDownLatch finish = new CountDownLatch(1);
    private final CountDownLatch interrupted = new CountDownLatch(1);

    private EngineWorkers workers;

    private UUID startWith(Duration grace) throws InterruptedException {
        workers = new EngineWorkers(runner, recovery,
                new WorkerProperties(true, 1, Duration.ofMillis(10)),
                new LeaseProperties(Duration.ofSeconds(30), Duration.ofSeconds(10)),
                new EngineProperties(Duration.ofSeconds(10)),
                grace);
        behaviour.next = context -> {
            running.countDown();
            try {
                finish.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                interrupted.countDown();
                throw e;
            }
            return new StepResult("{}", List.of(), () -> { });
        };
        UUID runId = launcher.start(WorkflowsForWorkerTests.FLOW, "first", "{}");
        workers.start();
        assertThat(running.await(5, TimeUnit.SECONDS)).isTrue();
        return runId;
    }

    @AfterEach
    void stop() {
        finish.countDown();
        workers.stop();
    }

    @Test
    void waitsForARunningStepAndClaimsNoMore() throws InterruptedException {
        UUID first = startWith(Duration.ofSeconds(20));
        UUID second = launcher.start(WorkflowsForWorkerTests.FLOW, "second", "{}");
        CountDownLatch stopped = new CountDownLatch(1);

        workers.stop(stopped::countDown);

        assertThat(stopped.await(300, TimeUnit.MILLISECONDS)).isFalse();
        finish.countDown();
        assertThat(stopped.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(stepStatus(jdbc, first)).isEqualTo("SUCCEEDED");
        assertThat(stepStatus(jdbc, second)).isEqualTo("READY");
        assertThat(outcomes(jdbc, second)).isEmpty();
    }

    @Test
    void interruptsAStepStillRunningAfterTheGraceAndLeavesItToLeaseExpiry() throws InterruptedException {
        UUID runId = startWith(Duration.ofMillis(200));

        workers.stop();

        assertThat(interrupted.await(2, TimeUnit.SECONDS)).isTrue();
        assertThat(workers.isRunning()).isFalse();
        assertThat(stepStatus(jdbc, runId)).isEqualTo("RUNNING");
        assertThat(outcomes(jdbc, runId)).containsExactly("open");
    }

    @Test
    void canBeStartedAgain() throws InterruptedException {
        startWith(Duration.ofSeconds(5));
        finish.countDown();
        workers.stop();
        behaviour.succeed();
        UUID second = launcher.start(WorkflowsForWorkerTests.FLOW, "second", "{}");

        workers.start();

        WorkerState.await(() -> stepStatus(jdbc, second).equals("SUCCEEDED"));
    }
}
