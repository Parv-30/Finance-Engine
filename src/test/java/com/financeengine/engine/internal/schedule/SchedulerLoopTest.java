package com.financeengine.engine.internal.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.financeengine.engine.internal.config.SchedulerProperties;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** The loop alone, with the scheduler stubbed out. */
class SchedulerLoopTest {

    private final DailyScheduler scheduler = mock(DailyScheduler.class);

    private SchedulerLoop loop(boolean enabled, Duration tick) {
        return new SchedulerLoop(scheduler, new SchedulerProperties(enabled, tick));
    }

    @Test
    void ticksAtStartupWithoutWaitingForTheInterval() throws Exception {
        CountDownLatch ticked = new CountDownLatch(1);
        doAnswer(call -> {
            ticked.countDown();
            return null;
        }).when(scheduler).tick();
        SchedulerLoop loop = loop(true, Duration.ofHours(1));

        loop.start();
        try {
            assertThat(ticked.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(loop.isRunning()).isTrue();
        } finally {
            loop.stop();
        }
        assertThat(loop.isRunning()).isFalse();
    }

    @Test
    void keepsTickingAfterFailures() throws Exception {
        CountDownLatch tickedAgain = new CountDownLatch(1);
        AtomicInteger ticks = new AtomicInteger();
        doAnswer(call -> {
            switch (ticks.incrementAndGet()) {
                case 1 -> throw new IllegalStateException("database down");
                case 2 -> throw new AssertionError("from a readiness check");
                default -> tickedAgain.countDown();
            }
            return null;
        }).when(scheduler).tick();
        SchedulerLoop loop = loop(true, Duration.ofMillis(5));

        loop.start();
        try {
            assertThat(tickedAgain.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            loop.stop();
        }
    }

    @Test
    void reportsThatItStoppedToSpring() throws Exception {
        CountDownLatch stopped = new CountDownLatch(1);
        SchedulerLoop loop = loop(true, Duration.ofHours(1));
        loop.start();

        loop.stop(stopped::countDown);

        assertThat(stopped.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(loop.isRunning()).isFalse();
    }

    @Test
    void switchedOffNothingStarts() {
        SchedulerLoop loop = loop(false, Duration.ofMillis(5));

        loop.start();

        assertThat(loop.isRunning()).isFalse();
        verifyNoInteractions(scheduler);
    }
}
