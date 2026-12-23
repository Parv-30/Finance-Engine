package com.financeengine.engine.internal.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.engine.internal.config.EngineProperties;
import com.financeengine.engine.internal.config.LeaseProperties;
import com.financeengine.engine.internal.config.WorkerProperties;
import com.financeengine.engine.internal.run.LeaseRecovery;
import com.financeengine.engine.internal.run.StepRunner;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The loops alone, with the engine stubbed out. */
class EngineWorkersTest {

    private final StepRunner runner = mock(StepRunner.class);
    private final LeaseRecovery recovery = mock(LeaseRecovery.class);

    private EngineWorkers workers(boolean enabled) {
        return new EngineWorkers(runner, recovery,
                new WorkerProperties(enabled, 1, Duration.ofMillis(5)),
                new LeaseProperties(Duration.ofSeconds(30), Duration.ofSeconds(10)),
                new EngineProperties(Duration.ofMillis(5)));
    }

    @Test
    void bothLoopsCarryOnAfterFailures() throws Exception {
        CountDownLatch claimedAgain = new CountDownLatch(1);
        CountDownLatch recoveredAgain = new CountDownLatch(1);
        AtomicInteger claims = new AtomicInteger();
        AtomicInteger passes = new AtomicInteger();
        when(runner.runNextStep(any(), any(), any())).thenAnswer(call -> switch (claims.incrementAndGet()) {
            case 1 -> throw new IllegalStateException("database down");
            case 2 -> throw new AssertionError("from a handler");
            default -> {
                claimedAgain.countDown();
                yield false;
            }
        });
        when(recovery.recoverExpired()).thenAnswer(call -> {
            if (passes.incrementAndGet() == 1) {
                throw new IllegalStateException("database down");
            }
            recoveredAgain.countDown();
            return 0;
        });
        EngineWorkers workers = workers(true);

        workers.start();
        try {
            assertThat(claimedAgain.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(recoveredAgain.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            workers.stop();
        }
        assertThat(workers.isRunning()).isFalse();
    }

    @Test
    void switchedOffNothingStarts() {
        EngineWorkers workers = workers(false);

        workers.start();

        assertThat(workers.isRunning()).isFalse();
    }
}
