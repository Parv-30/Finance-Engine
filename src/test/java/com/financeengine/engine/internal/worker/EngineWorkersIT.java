package com.financeengine.engine.internal.worker;

import static com.financeengine.engine.internal.worker.WorkerState.await;
import static com.financeengine.engine.internal.worker.WorkerState.outcomes;
import static com.financeengine.engine.internal.worker.WorkerState.stepStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.run.StepClaimer;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** The application with its workers on. Closed afterwards, so they do not outlive this class. */
@DatabaseTest
@Import(WorkflowsForWorkerTests.class)
@TestPropertySource(properties = {
        "finance.engine.workers.enabled=true",
        "finance.engine.workers.poll=20ms",
        "finance.engine.recovery-interval=50ms"})
@DirtiesContext
class EngineWorkersIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private StepClaimer claimer;

    @Autowired
    private EngineWorkers workers;

    @Autowired
    private WorkflowsForWorkerTests.Behaviour behaviour;

    @BeforeEach
    void succeed() {
        behaviour.succeed();
    }

    @Test
    void theWorkersRunAStartedWorkflow() throws InterruptedException {
        assertThat(workers.isRunning()).isTrue();

        UUID runId = launcher.start(WorkflowsForWorkerTests.FLOW, "a", "{}");

        await(() -> stepStatus(jdbc, runId).equals("SUCCEEDED"));
        assertThat(outcomes(jdbc, runId)).containsExactly("SUCCEEDED");
    }

    @Test
    void theRecoveryLoopBringsBackAStepWhoseWorkerDied() throws InterruptedException {
        // Holds the workers off while the step is taken as a process that then dies would take it.
        workers.stop();
        UUID runId = launcher.start(WorkflowsForWorkerTests.FLOW, "b", "{}");
        claimer.claim("a-dead-process", Duration.ofMillis(100)).orElseThrow();
        workers.start();

        await(() -> stepStatus(jdbc, runId).equals("SUCCEEDED"));
        assertThat(outcomes(jdbc, runId)).containsExactly("LEASE_EXPIRED", "SUCCEEDED");
    }
}
