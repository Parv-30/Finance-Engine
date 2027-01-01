package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NavCollectionWorkflowTest {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final FakeNavSource source = new FakeNavSource();
    private final NavLoader loader = mock(NavLoader.class);
    private final NavCoverage coverage = mock(NavCoverage.class);

    private WorkflowDefinition workflow(boolean historyEnabled, boolean scheduleEnabled) {
        URI unused = URI.create("http://127.0.0.1:1/unused");
        var properties = new NavProperties(unused, unused, historyEnabled, scheduleEnabled, INDIA,
                Path.of("unused"), 1000, 1, BigDecimal.TEN, 7, 31, true,
                Duration.ofMinutes(2), new BigDecimal("25"), 30);
        Clock clock = Clock.fixed(Instant.parse("2026-12-23T10:00:00Z"), ZoneOffset.UTC);
        return new NavCollectionWorkflow(source, loader, coverage, clock, properties).definition();
    }

    @Test
    void hasTheFourStepsWithTheirRetriesAndTimeouts() {
        WorkflowDefinition workflow = workflow(true, true);
        var fetching = new RetryPolicy(5, Duration.ofMinutes(5), 3, Duration.ofHours(2));
        var loading = new RetryPolicy(3, Duration.ofMinutes(1), 3, Duration.ofHours(2));

        assertThat(workflow.name()).isEqualTo("marketdata.nav-collection");
        assertThat(workflow.version()).isEqualTo(1);
        assertThat(workflow.aiRepairAllowed()).isTrue();
        assertThat(workflow.steps()).extracting(StepDefinition::name)
                .containsExactly("fetch-latest", "load-latest", "fetch-history", "load-history");
        assertThat(workflow.steps()).extracting(StepDefinition::retry)
                .containsExactly(fetching, loading, fetching, loading);
        assertThat(workflow.steps()).extracting(StepDefinition::timeout).containsOnly(Duration.ofMinutes(3));
    }

    @Test
    void theScheduleUsesTheZoneAndTheOnlineCheck() {
        var schedule = workflow(true, true).schedule().orElseThrow();

        assertThat(schedule.zone()).isEqualTo(INDIA);
        source.online = false;
        assertThat(schedule.readiness().isReady()).isFalse();
        source.online = true;
        assertThat(schedule.readiness().isReady()).isTrue();
    }

    @Test
    void withTheScheduleOffThereIsNone() {
        assertThat(workflow(true, false).schedule()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void aFailedDownloadWhileOfflineDefersTheStepForFiveMinutes(int step) {
        source.failure = new IOException("made-up failure");
        source.online = false;

        assertThatThrownBy(() -> execute(workflow(true, true), step, "{}"))
                .isInstanceOfSatisfying(StepDeferredException.class,
                        deferred -> assertThat(deferred.delay()).isEqualTo(Duration.ofMinutes(5)));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 2})
    void aFailedDownloadWhileOnlineFailsTheStep(int step) {
        source.failure = new IOException("made-up failure");

        assertThatThrownBy(() -> execute(workflow(true, true), step, "{}")).isSameAs(source.failure);
    }

    @Test
    void withHistoryOffTheLastTwoStepsSucceedAndDoNothing() throws Exception {
        WorkflowDefinition workflow = workflow(false, true);

        StepResult fetched = execute(workflow, 2, "{}");
        StepResult loaded = execute(workflow, 3, fetched.outputJson());
        fetched.writes().run();
        loaded.writes().run();

        assertThat(loaded.outputJson()).isEqualTo("{\"inserted\":0,\"held\":0,\"skippedZero\":0}");
        assertThat(fetched.events()).isEmpty();
        assertThat(loaded.events()).isEmpty();
        assertThat(source.downloads).isZero();
        verifyNoInteractions(loader, coverage);
    }

    private static StepResult execute(WorkflowDefinition workflow, int step, String input) throws Exception {
        StepDefinition definition = workflow.steps().get(step);
        return definition.handler().execute(
                new StepContext(UUID.randomUUID(), definition.name(), 1, "key", input));
    }
}
