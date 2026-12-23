package com.financeengine.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The contracts of RFC 0001 and RFC 0002: building each type also checks its shape. */
class ContractsTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");

    @Test
    void aWorkflowIsDefinedByStepsRetryTimeoutAndSchedule() throws Exception {
        StepHandler handler = context -> new StepResult(context.inputJson(), List.of(), () -> { });
        RetryPolicy retry = new RetryPolicy(3, Duration.ofMinutes(1), 2.0, Duration.ofHours(1));
        StepDefinition step = new StepDefinition("fetch", handler, retry, Duration.ofMinutes(3));
        Schedule schedule = new Schedule(INDIA, () -> true);

        WorkflowDefinition definition =
                new WorkflowDefinition("test.flow", 1, List.of(step), Optional.of(schedule), false);
        StepContext context = new StepContext(UUID.randomUUID(), "fetch", 1, "run:fetch", "{\"a\":1}");

        assertThat(definition.steps().getFirst().handler().execute(context).outputJson()).isEqualTo("{\"a\":1}");
        assertThat(definition.schedule().orElseThrow().readiness().isReady()).isTrue();
    }

    @Test
    void changingTheListGivenToADefinitionDoesNotChangeIt() {
        List<StepDefinition> steps = new ArrayList<>();
        steps.add(new StepDefinition("fetch", context -> null,
                new RetryPolicy(1, Duration.ZERO, 1, Duration.ZERO), Duration.ofSeconds(1)));
        WorkflowDefinition definition = new WorkflowDefinition("test.flow", 1, steps, Optional.empty(), false);

        steps.clear();

        assertThat(definition.steps()).hasSize(1);
    }

    @Test
    void aStepResultAlwaysHasOutputEventsAndWrites() {
        assertThatThrownBy(() -> new StepResult(null, List.of(), () -> { }))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("outputJson");
        assertThatThrownBy(() -> new StepResult("{}", null, () -> { }))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StepResult("{}", List.of(), null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("writes");
    }

    @Test
    void exceptionsSayWhatHappened() {
        IllegalStateException cause = new IllegalStateException("boom");
        UUID runId = UUID.randomUUID();

        assertThat(new PermanentStepException("bad file")).hasMessage("bad file");
        assertThat(new PermanentStepException("bad file", cause)).hasMessage("bad file").hasCause(cause);
        StepDeferredException deferred = new StepDeferredException("offline", Duration.ofMinutes(5));
        assertThat(deferred).hasMessage("offline");
        assertThat(deferred.delay()).isEqualTo(Duration.ofMinutes(5));
        assertThat(new UnknownWorkflowException("test.none")).hasMessageContaining("test.none");
        assertThat(new RunNotFoundException(runId)).hasMessageContaining(runId.toString());
        assertThat(new RunNotFailedException(runId)).hasMessageContaining(runId.toString());
    }

    @Test
    void aLauncherAndAnEventConsumerCanBeImplemented() {
        UUID runId = UUID.randomUUID();
        WorkflowLauncher launcher = (name, runKey, inputJson) -> runId;
        List<Event> received = new ArrayList<>();
        EventHandler consumer = new EventHandler() {
            @Override
            public String consumerName() {
                return "test";
            }

            @Override
            public String eventType() {
                return "test.happened";
            }

            @Override
            public int eventVersion() {
                return 1;
            }

            @Override
            public void handle(Event event) {
                received.add(event);
            }
        };
        NewEvent published = new NewEvent("test.happened", 1, "a", "{}");
        Event delivered = new Event(UUID.randomUUID(), published.type(), published.version(),
                published.aggregateId(), published.payloadJson(), "trace", NOW);

        consumer.handle(delivered);

        assertThat(launcher.start("test.flow", "key", "{}")).isEqualTo(runId);
        assertThat(received).containsExactly(delivered);
    }

    @Test
    void runsAreDescribedForReading() {
        RunSummary run = new RunSummary(UUID.randomUUID(), "test.flow", 1, "key", RunStatus.RUNNING,
                "trace", NOW, null);
        AttemptView attempt = new AttemptView(1, "worker", NOW, NOW, "FAILED", "boom");
        StepView step = new StepView("fetch", 1, StepStatus.READY, 1, NOW, "boom", null, List.of(attempt));
        RunDetail detail = new RunDetail(run, List.of(step));
        WorkflowSummary workflow = new WorkflowSummary("test.flow", 1, Optional.of(INDIA),
                Optional.of(LocalDate.parse("2026-12-23")));
        EngineRuns runs = new EngineRuns() {
            @Override
            public List<WorkflowSummary> workflows() {
                return List.of(workflow);
            }

            @Override
            public List<RunSummary> runs(RunQuery query) {
                return List.of(run);
            }

            @Override
            public Optional<RunDetail> run(UUID runId) {
                return Optional.of(detail);
            }

            @Override
            public void retry(UUID runId) {
                throw new RunNotFoundException(runId);
            }
        };

        assertThat(runs.workflows()).containsExactly(workflow);
        assertThat(runs.runs(new RunQuery(Optional.empty(), Optional.of(RunStatus.FAILED), 50)))
                .containsExactly(run);
        assertThat(runs.run(run.id())).contains(detail);
        assertThatThrownBy(() -> runs.retry(run.id())).isInstanceOf(RunNotFoundException.class);
    }

    @Test
    void statusesAreThoseOfTheRfc() {
        assertThat(RunStatus.values()).extracting(Enum::name).containsExactly("RUNNING", "SUCCEEDED", "FAILED");
        assertThat(StepStatus.values()).extracting(Enum::name)
                .containsExactly("READY", "RUNNING", "SUCCEEDED", "DEAD");
    }

    @Test
    void aRunQueryTakesFromOneToTwoHundredRuns() {
        assertThat(query(1).limit()).isOne();
        assertThat(query(200).limit()).isEqualTo(200);
        assertThatThrownBy(() -> query(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> query(201)).isInstanceOf(IllegalArgumentException.class);
    }

    private static RunQuery query(int limit) {
        return new RunQuery(Optional.empty(), Optional.empty(), limit);
    }
}
