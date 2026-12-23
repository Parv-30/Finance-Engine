package com.financeengine.engine.internal.worker;

import static com.financeengine.engine.internal.worker.WorkerState.outcomes;
import static com.financeengine.engine.internal.worker.WorkerState.stepStatus;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.config.SchedulerProperties;
import com.financeengine.support.DatabaseTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
@Import(WorkflowsForWorkerTests.class)
class WorkersOffByDefaultIT {

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private EngineWorkers workers;

    @Autowired
    private SchedulerProperties scheduler;

    @Test
    void noStepIsClaimedUnlessATestTurnsTheWorkersOn() throws InterruptedException {
        UUID runId = launcher.start(WorkflowsForWorkerTests.FLOW, "a", "{}");

        // Longer than the default poll of one second.
        Thread.sleep(1500);

        assertThat(workers.isRunning()).isFalse();
        assertThat(scheduler.enabled()).isFalse();
        assertThat(stepStatus(jdbc, runId)).isEqualTo("READY");
        assertThat(outcomes(jdbc, runId)).isEmpty();
    }
}
