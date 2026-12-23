package com.financeengine.engine.internal.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.ReadinessCheck;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.config.SchedulerProperties;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import com.financeengine.engine.internal.run.LeaseTerms;
import com.financeengine.engine.internal.run.ShutdownSignal;
import com.financeengine.engine.internal.run.StepRunner;
import com.financeengine.support.DatabaseTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class DailySchedulerIT {

    private static final String DAILY = "test.daily";
    private static final String OTHER = "test.other-daily";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    // 15:30 on 23 December in India.
    private static final Instant AFTERNOON = Instant.parse("2026-12-23T10:00:00Z");

    private static final FakeReadiness READINESS = new FakeReadiness();
    private static final FakeReadiness OTHER_READINESS = new FakeReadiness();

    static final class FakeReadiness implements ReadinessCheck {

        private boolean ready;
        private RuntimeException failure;
        private int calls;

        @Override
        public boolean isReady() {
            calls++;
            if (failure != null) {
                throw failure;
            }
            return ready;
        }

        private void reset() {
            ready = false;
            failure = null;
            calls = 0;
        }
    }

    static final class SettableClock extends Clock {

        private Instant now = AFTERNOON;

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Workflows {

        @Bean
        WorkflowDefinition dailyWorkflow() {
            return scheduled(DAILY, READINESS);
        }

        @Bean
        WorkflowDefinition otherDailyWorkflow() {
            return scheduled(OTHER, OTHER_READINESS);
        }

        private static WorkflowDefinition scheduled(String name, ReadinessCheck readiness) {
            StepHandler failing = context -> {
                throw new PermanentStepException("made-up failure");
            };
            var step = new StepDefinition("only", failing,
                    new RetryPolicy(1, Duration.ZERO, 1.0, Duration.ZERO), Duration.ofSeconds(5));
            return new WorkflowDefinition(name, 1, List.of(step),
                    Optional.of(new Schedule(INDIA, readiness)), false);
        }
    }

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private WorkflowRegistry registry;

    @Autowired
    private StepRunner runner;

    @Autowired
    private SchedulerLoop applicationLoop;

    private final SettableClock clock = new SettableClock();
    private DailyScheduler scheduler;

    @BeforeEach
    void wire() {
        READINESS.reset();
        OTHER_READINESS.reset();
        scheduler = newScheduler();
    }

    @Test
    void startsOneRunADayWithoutCheckingAgainOnceItExists() {
        READINESS.ready = true;

        scheduler.tick();
        scheduler.tick();
        newScheduler().tick();

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-23");
        assertThat(count("step_run")).isEqualTo(1);
        assertThat(READINESS.calls).isEqualTo(1);
        assertThat(jdbc.sql("select input from engine.workflow_run").query(String.class).single())
                .isEqualTo("{}");
    }

    @Test
    void leavesNoTraceWhileNotReadyAndStartsOnceReady() {
        scheduler.tick();
        scheduler.tick();

        assertThat(count("workflow_run")).isZero();
        assertThat(count("step_run")).isZero();
        assertThat(count("step_attempt")).isZero();
        assertThat(READINESS.calls).isEqualTo(2);

        clock.now = AFTERNOON.plus(Duration.ofHours(3));
        READINESS.ready = true;
        scheduler.tick();

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-23");
    }

    @Test
    void theDayChangesAtMidnightInTheSchedulesZone() {
        READINESS.ready = true;
        clock.now = Instant.parse("2026-12-23T18:29:59Z");
        scheduler.tick();

        clock.now = Instant.parse("2026-12-23T18:30:00Z");
        scheduler.tick();
        scheduler.tick();

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-23", "daily:2026-12-24");
    }

    @Test
    void daysThatWereNeverReadyGetNoRun() {
        for (int day = 0; day < 3; day++) {
            clock.now = AFTERNOON.plus(Duration.ofDays(day));
            scheduler.tick();
        }
        clock.now = AFTERNOON.plus(Duration.ofDays(3));
        READINESS.ready = true;

        scheduler.tick();

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-26");
    }

    @Test
    void aFailedDailyRunIsNotRepeatedThatDay() {
        READINESS.ready = true;
        scheduler.tick();
        runner.runNextStep("worker-1",
                new LeaseTerms(Duration.ofSeconds(30), Duration.ofSeconds(10)), new ShutdownSignal());
        assertThat(jdbc.sql("select status from engine.workflow_run").query(String.class).single())
                .isEqualTo("FAILED");

        scheduler.tick();

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-23");
    }

    @Test
    void aManualRunDoesNotCountAsTheDaysRun() {
        launcher.start(DAILY, "manual:2026-12-23", "{}");
        READINESS.ready = true;

        scheduler.tick();

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-23", "manual:2026-12-23");
    }

    @Test
    void oneFailingWorkflowDoesNotHoldBackTheOthers() {
        READINESS.failure = new IllegalStateException("made-up failure");
        OTHER_READINESS.ready = true;

        assertThatThrownBy(scheduler::tick).isSameAs(READINESS.failure);

        assertThat(runKeys(OTHER)).containsExactly("daily:2026-12-23");
        assertThat(runKeys(DAILY)).isEmpty();
    }

    @Test
    void theLoopTicksAsSoonAsItStarts() throws InterruptedException {
        READINESS.ready = true;
        var loop = new SchedulerLoop(scheduler, new SchedulerProperties(true, Duration.ofHours(1)));

        loop.start();
        try {
            long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (runKeys(DAILY).isEmpty() && System.nanoTime() < deadline) {
                Thread.sleep(20);
            }
        } finally {
            loop.stop();
        }

        assertThat(runKeys(DAILY)).containsExactly("daily:2026-12-23");
    }

    @Test
    void theApplicationsSchedulerIsOffInTests() {
        assertThat(applicationLoop.isRunning()).isFalse();
    }

    private DailyScheduler newScheduler() {
        return new DailyScheduler(registry, launcher, jdbc, clock);
    }

    private List<String> runKeys(String workflow) {
        return jdbc.sql("select run_key from engine.workflow_run where workflow_name = ? order by run_key")
                .param(workflow)
                .query(String.class)
                .list();
    }

    private int count(String table) {
        return jdbc.sql("select count(*) from engine." + table).query(Integer.class).single();
    }
}
