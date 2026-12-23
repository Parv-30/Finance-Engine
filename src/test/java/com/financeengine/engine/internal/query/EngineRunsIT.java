package com.financeengine.engine.internal.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.financeengine.engine.api.AttemptView;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.RunDetail;
import com.financeengine.engine.api.RunNotFailedException;
import com.financeengine.engine.api.RunNotFoundException;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.StepStatus;
import com.financeengine.engine.api.StepView;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.api.WorkflowSummary;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import com.financeengine.engine.internal.run.ClaimedStep;
import com.financeengine.engine.internal.run.LeaseRecovery;
import com.financeengine.engine.internal.run.LeaseTerms;
import com.financeengine.engine.internal.run.ShutdownSignal;
import com.financeengine.engine.internal.run.StepClaimer;
import com.financeengine.engine.internal.run.StepCompleter;
import com.financeengine.engine.internal.run.StepRunner;
import com.financeengine.support.DatabaseTest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class EngineRunsIT {

    private static final String FLOW = "test.flow";
    private static final String DAILY = "test.daily";
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final Instant DAWN = Instant.parse("2026-12-23T00:00:00Z");
    private static final Duration LEASE = Duration.ofSeconds(30);

    /** Names of the steps that fail while listed. */
    private static final Set<String> BROKEN = ConcurrentHashMap.newKeySet();
    /** "run step" of each handler call. */
    private static final Queue<String> CALLS = new ConcurrentLinkedQueue<>();

    @TestConfiguration(proxyBeanMethods = false)
    static class Workflows {

        @Bean
        WorkflowDefinition flow() {
            return new WorkflowDefinition(FLOW, 1, List.of(step("fetch"), step("load")), Optional.empty(), false);
        }

        @Bean
        WorkflowDefinition scheduledVersion() {
            var daily = Optional.of(new Schedule(INDIA, () -> false));
            return new WorkflowDefinition(DAILY, 1, List.of(step("only")), daily, false);
        }

        @Bean
        WorkflowDefinition laterVersion() {
            return new WorkflowDefinition(DAILY, 2, List.of(step("only")), Optional.empty(), false);
        }

        private static StepDefinition step(String name) {
            StepHandler handler = context -> {
                CALLS.add(context.runId() + " " + name);
                if (BROKEN.contains(name)) {
                    throw new IllegalStateException(name + " is broken");
                }
                return new StepResult("{\"from\":\"" + name + "\"}", List.of(), () -> { });
            };
            return new StepDefinition(name, handler,
                    new RetryPolicy(2, Duration.ZERO, 1.0, Duration.ZERO), Duration.ofSeconds(5));
        }
    }

    @Autowired
    private EngineRuns runs;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private WorkflowRegistry registry;

    @Autowired
    private StepRunner runner;

    @Autowired
    private StepClaimer claimer;

    @Autowired
    private StepCompleter completer;

    @Autowired
    private LeaseRecovery recovery;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @BeforeEach
    void reset() {
        BROKEN.clear();
        CALLS.clear();
    }

    @Test
    void listsEachWorkflowOnceWithItsScheduleAndLastScheduledDate() {
        launcher.start(DAILY, "daily:2026-12-21", "{}");
        launcher.start(DAILY, "daily:2026-12-22", "{}");
        launcher.start(DAILY, "manual:zzz", "{}");
        launcher.start(FLOW, "manual:a", "{}");

        // The application's own workflows are registered too.
        assertThat(runs.workflows()).filteredOn(workflow -> workflow.name().startsWith("test.")).containsExactly(
                new WorkflowSummary(DAILY, 2, Optional.of(INDIA), Optional.of(LocalDate.of(2026, 12, 22))),
                new WorkflowSummary(FLOW, 1, Optional.empty(), Optional.empty()));
    }

    @Test
    void listsRunsNewestFirstUpToTheLimit() {
        UUID oldest = startAt(FLOW, "a", 1);
        UUID newest = startAt(FLOW, "b", 3);
        UUID middle = startAt(DAILY, "c", 2);

        assertThat(ids(Optional.empty(), Optional.empty(), 200)).containsExactly(newest, middle, oldest);
        assertThat(ids(Optional.empty(), Optional.empty(), 2)).containsExactly(newest, middle);
        assertThat(ids(Optional.empty(), Optional.empty(), 1)).containsExactly(newest);
    }

    @Test
    void filtersRunsByWorkflowAndStatus() {
        UUID failed = failedRun("a");
        createdAt(failed, 1);
        UUID running = startAt(FLOW, "b", 2);
        UUID other = startAt(DAILY, "c", 3);

        assertThat(ids(Optional.of(FLOW), Optional.empty(), 50)).containsExactly(running, failed);
        assertThat(ids(Optional.empty(), Optional.of(RunStatus.RUNNING), 50)).containsExactly(other, running);
        assertThat(ids(Optional.of(FLOW), Optional.of(RunStatus.FAILED), 50)).containsExactly(failed);
        assertThat(ids(Optional.of(FLOW), Optional.of(RunStatus.SUCCEEDED), 50)).isEmpty();
        assertThat(ids(Optional.of("test.unknown"), Optional.empty(), 50)).isEmpty();
        // The limit counts matching runs only.
        assertThat(ids(Optional.empty(), Optional.of(RunStatus.FAILED), 1)).containsExactly(failed);
    }

    @Test
    void showsARunWithItsStepsAndAttempts() {
        UUID runId = failedRun("a");

        RunDetail detail = runs.run(runId).orElseThrow();

        RunSummary run = detail.run();
        assertThat(run.id()).isEqualTo(runId);
        assertThat(run.workflowName()).isEqualTo(FLOW);
        assertThat(run.workflowVersion()).isEqualTo(1);
        assertThat(run.runKey()).isEqualTo("a");
        assertThat(run.status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.traceId()).isNotBlank();
        assertThat(run.finishedAt()).isAfterOrEqualTo(run.createdAt());
        assertThat(runs.runs(new RunQuery(Optional.empty(), Optional.empty(), 1))).containsExactly(run);

        assertThat(detail.steps()).extracting(StepView::name, StepView::seq, StepView::status,
                        StepView::attempt, StepView::lastError, StepView::outputJson)
                .containsExactly(
                        tuple("fetch", 1, StepStatus.SUCCEEDED, 1, null,
                                "{\"from\":\"fetch\"}"),
                        tuple("load", 2, StepStatus.DEAD, 2,
                                "java.lang.IllegalStateException: load is broken", null));
        assertThat(detail.steps().getLast().availableAt()).isNotNull();
        assertThat(detail.steps().getFirst().attempts()).extracting(AttemptView::outcome)
                .containsExactly("SUCCEEDED");
        assertThat(detail.steps().getLast().attempts())
                .extracting(AttemptView::attempt, AttemptView::workerId, AttemptView::outcome, AttemptView::error)
                .containsExactly(
                        tuple(1, "worker-1", "FAILED",
                                "java.lang.IllegalStateException: load is broken"),
                        tuple(2, "worker-1", "FAILED",
                                "java.lang.IllegalStateException: load is broken"));
        assertThat(detail.steps().getLast().attempts()).allSatisfy(attempt ->
                assertThat(attempt.finishedAt()).isAfterOrEqualTo(attempt.startedAt()));
    }

    @Test
    void showsARunningAttemptAsUnfinished() {
        UUID runId = launcher.start(FLOW, "a", "{}");
        claim();

        StepView step = runs.run(runId).orElseThrow().steps().getFirst();

        assertThat(step.status()).isEqualTo(StepStatus.RUNNING);
        assertThat(step.attempts()).singleElement().satisfies(attempt -> {
            assertThat(attempt.finishedAt()).isNull();
            assertThat(attempt.outcome()).isNull();
            assertThat(attempt.error()).isNull();
        });
        assertThat(runs.run(runId).orElseThrow().run().finishedAt()).isNull();
    }

    @Test
    void anUnknownRunIsNotShownAndCannotBeRetried() {
        UUID unknown = UUID.randomUUID();

        assertThat(runs.run(unknown)).isEmpty();
        assertThatThrownBy(() -> runs.retry(unknown)).isInstanceOf(RunNotFoundException.class);
    }

    @Test
    void onlyAFailedRunIsRetried() {
        UUID runId = launcher.start(FLOW, "a", "{}");
        RunDetail waiting = runs.run(runId).orElseThrow();
        assertThatThrownBy(() -> runs.retry(runId)).isInstanceOf(RunNotFailedException.class);
        assertThat(runs.run(runId)).contains(waiting);

        drain();
        RunDetail succeeded = runs.run(runId).orElseThrow();
        assertThat(succeeded.run().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThatThrownBy(() -> runs.retry(runId)).isInstanceOf(RunNotFailedException.class);
        assertThat(runs.run(runId)).contains(succeeded);
    }

    @Test
    void retryMakesTheDeadStepDueWithNoAttemptsUsed() {
        UUID runId = failedRun("a");
        RunDetail failed = runs.run(runId).orElseThrow();
        Instant later = Instant.parse("2027-01-05T08:00:00.123456Z");

        new JdbcEngineRuns(registry, jdbc, transactions, Clock.fixed(later, ZoneOffset.UTC)).retry(runId);

        RunDetail retried = runs.run(runId).orElseThrow();
        assertThat(retried.run().status()).isEqualTo(RunStatus.RUNNING);
        assertThat(retried.run().finishedAt()).isNull();
        assertThat(retried.steps().getFirst()).isEqualTo(failed.steps().getFirst());
        StepView load = retried.steps().getLast();
        assertThat(load.status()).isEqualTo(StepStatus.READY);
        assertThat(load.attempt()).isZero();
        assertThat(load.availableAt()).isEqualTo(later);
        // The history of what went wrong stays.
        assertThat(load.lastError()).isEqualTo(failed.steps().getLast().lastError());
        assertThat(load.attempts()).isEqualTo(failed.steps().getLast().attempts());
        assertThat(jdbc.sql("select count(*) from engine.step_run where run_id = ? and finished_at is null")
                .param(runId).query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void aRetriedRunResumesFromTheDeadStepWithAFullAttemptBudget() {
        UUID runId = failedRun("a");

        runs.retry(runId);
        drain();

        // Two more attempts were allowed before it died again.
        assertThat(runs.run(runId).orElseThrow().run().status()).isEqualTo(RunStatus.FAILED);
        assertThat(calls(runId, "load")).isEqualTo(4);

        BROKEN.clear();
        runs.retry(runId);
        drain();

        RunDetail done = runs.run(runId).orElseThrow();
        assertThat(done.run().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(done.steps().getLast().status()).isEqualTo(StepStatus.SUCCEEDED);
        assertThat(done.steps().getLast().attempt()).isEqualTo(1);
        assertThat(done.steps().getLast().attempts()).hasSize(5);
        assertThat(calls(runId, "fetch")).isEqualTo(1);
    }

    @Test
    void ofTwoRetriesAtOnceExactlyOneTakesEffect() throws Exception {
        UUID runId = failedRun("a");

        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<Boolean>> retries = new ArrayList<>();
            // Holds both back until each has arrived at the run, so that they truly overlap.
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.sql("select id from engine.workflow_run where id = ? for update")
                        .param(runId).query().singleRow();
                retries.add(threads.submit(() -> retried(runId)));
                retries.add(threads.submit(() -> retried(runId)));
                awaitBlockedSessions(2);
            });

            assertThat(List.of(retries.get(0).get(10, TimeUnit.SECONDS), retries.get(1).get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(runs.run(runId).orElseThrow().run().status()).isEqualTo(RunStatus.RUNNING);
    }

    @Test
    void aWorkerSeesNothingOfARetryUntilAllOfItIsCommitted() throws Exception {
        UUID runId = failedRun("a");

        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                runs.retry(runId);
                assertThat(thread.submit(() -> claimer.claim("worker-2", LEASE)))
                        .succeedsWithin(5, TimeUnit.SECONDS)
                        .isEqualTo(Optional.empty());
            });
        }

        assertThat(claim()).extracting(ClaimedStep::stepName, ClaimedStep::attempt).containsExactly("load", 1);
    }

    @Test
    void aRetryDuringTheFailureItselfIsRefusedWithoutWaiting() throws Exception {
        UUID runId = launcher.start(FLOW, "a", "{}");
        ClaimedStep claimed = claim();

        try (ExecutorService thread = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                completer.fail(claimed, new PermanentStepException("made-up failure"));
                assertThat(thread.submit(() -> retried(runId)))
                        .succeedsWithin(5, TimeUnit.SECONDS)
                        .isEqualTo(false);
            });
        }

        assertThat(runs.run(runId).orElseThrow().run().status()).isEqualTo(RunStatus.FAILED);
    }

    @Test
    void workersThatLostTheirLeaseCannotTouchARetriedStep() {
        UUID runId = launcher.start(FLOW, "a", "{}");
        ClaimedStep expired = claimer.claim("worker-1", Duration.ZERO).orElseThrow();
        assertThat(recovery.recoverExpired()).isEqualTo(1);
        ClaimedStep killed = claim();
        completer.fail(killed, new PermanentStepException("made-up failure"));
        runs.retry(runId);
        RunDetail retried = runs.run(runId).orElseThrow();

        for (ClaimedStep stale : List.of(expired, killed)) {
            assertThat(completer.complete(stale, new StepResult("{}", List.of(), () -> { }))).isFalse();
            assertThat(completer.fail(stale, new PermanentStepException("late"))).isFalse();
            assertThat(claimer.extendLease(stale, LEASE)).isFalse();
        }

        assertThat(runs.run(runId)).contains(retried);
    }

    @Test
    void retriesRacingWorkersRunEachDeadStepOnceMore() throws Exception {
        List<UUID> failed = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            failed.add(failedRun("run-" + i));
        }
        BROKEN.clear();
        CALLS.clear();
        AtomicInteger accepted = new AtomicInteger();
        CyclicBarrier start = new CyclicBarrier(4);

        try (ExecutorService threads = Executors.newFixedThreadPool(4)) {
            List<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                String workerId = "worker-" + i;
                tasks.add(threads.submit(() -> {
                    start.await();
                    Instant deadline = Instant.now().plusSeconds(30);
                    while (ids(Optional.empty(), Optional.of(RunStatus.SUCCEEDED), 200).size() < failed.size()
                            && Instant.now().isBefore(deadline)) {
                        runner.runNextStep(workerId, new LeaseTerms(LEASE, Duration.ofSeconds(1)),
                                new ShutdownSignal());
                    }
                    return null;
                }));
                tasks.add(threads.submit(() -> {
                    start.await();
                    failed.forEach(runId -> {
                        if (retried(runId)) {
                            accepted.incrementAndGet();
                        }
                    });
                    return null;
                }));
            }
            for (Future<?> task : tasks) {
                task.get(60, TimeUnit.SECONDS);
            }
        }

        assertThat(accepted.get()).isEqualTo(failed.size());
        assertThat(ids(Optional.empty(), Optional.of(RunStatus.SUCCEEDED), 200))
                .containsExactlyInAnyOrderElementsOf(failed);
        assertThat(CALLS).containsExactlyInAnyOrderElementsOf(
                failed.stream().map(runId -> runId + " load").toList());
    }

    private boolean retried(UUID runId) {
        try {
            runs.retry(runId);
            return true;
        } catch (RunNotFailedException e) {
            return false;
        }
    }

    // pg_locks is read live, even inside the transaction that holds the others up.
    private void awaitBlockedSessions(int sessions) {
        Instant deadline = Instant.now().plusSeconds(5);
        while (jdbc.sql("select count(distinct pid) from pg_locks where not granted")
                .query(Integer.class).single() < sessions) {
            assertThat(Instant.now()).as("both retries are waiting").isBefore(deadline);
            Thread.onSpinWait();
        }
    }

    /** A run whose first step succeeded and whose second used up its attempts. */
    private UUID failedRun(String runKey) {
        BROKEN.add("load");
        UUID runId = launcher.start(FLOW, runKey, "{}");
        drain();
        return runId;
    }

    private void drain() {
        while (runner.runNextStep("worker-1", new LeaseTerms(LEASE, Duration.ofSeconds(1)), new ShutdownSignal())) {
            // Until no step is due.
        }
    }

    private ClaimedStep claim() {
        return claimer.claim("worker-1", LEASE).orElseThrow();
    }

    private UUID startAt(String workflow, String runKey, int hour) {
        UUID runId = launcher.start(workflow, runKey, "{}");
        createdAt(runId, hour);
        return runId;
    }

    // The application's clock is the real one, so the order is set here.
    private void createdAt(UUID runId, int hour) {
        OffsetDateTime time = DAWN.plus(Duration.ofHours(hour)).atOffset(ZoneOffset.UTC);
        jdbc.sql("update engine.workflow_run set created_at = ? where id = ?").params(time, runId).update();
    }

    private List<UUID> ids(Optional<String> workflow, Optional<RunStatus> status, int limit) {
        return runs.runs(new RunQuery(workflow, status, limit)).stream().map(RunSummary::id).toList();
    }

    private long calls(UUID runId, String step) {
        return CALLS.stream().filter((runId + " " + step)::equals).count();
    }
}
