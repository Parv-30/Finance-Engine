package com.financeengine.engine.internal.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.ProposedBy;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ExamineStepTest {

    private static final Instant NOW = Instant.parse("2026-12-31T10:00:00Z");

    private final UUID runId = UUID.randomUUID();
    private final FailedStep failed = new FailedStep(runId, "test.public", 1, "fetch", "{}",
            "java.io.IOException", NOW.minusSeconds(5));

    private final RepairStore store = mock(RepairStore.class);
    private final FakeStepRepair repair = new FakeStepRepair("test.public");
    private final StepRepairs repairs = mock(StepRepairs.class);
    private final ExamineStep examine =
            new ExamineStep(store, () -> repairs, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void aDeadStep() {
        when(repairs.of("test.public")).thenReturn(Optional.of(repair));
        when(store.deadStep(runId, "fetch")).thenReturn(Optional.of(failed));
        when(store.lockIfStillDead(failed)).thenReturn(true);
    }

    private StepResult execute() {
        return examine.execute(new StepContext(UUID.randomUUID(), "examine", 1, "key",
                "{\"runId\":\"" + runId + "\",\"stepName\":\"fetch\"}"));
    }

    @Test
    void writesNothingBeforeTheStepCompletes() {
        execute();

        assertThat(repair.examined).containsExactly(failed);
        verify(store, never()).insert(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void aProposalIsStored() {
        repair.outcome = step -> new RepairOutcome.Proposed("header-a", "{\"p\":1}", ProposedBy.RULES,
                "{\"e\":2}");

        execute().writes().run();

        verify(store).insert(failed, RepairStatus.PROPOSED, "header-a", ProposedBy.RULES, null, "{\"p\":1}",
                "{\"e\":2}");
        verify(store, never()).retry(any(), any());
    }

    @Test
    void aFaultThatCannotBeRepairedIsStoredWithItsReason() {
        execute().writes().run();

        verify(store).insert(failed, RepairStatus.NOT_REPAIRABLE, "unknown", null, "Nothing to try", null, null);
        verify(store, never()).retry(any(), any());
    }

    @Test
    void aRetryIsRecordedAndTheRunMadeDueAfterTheWait() {
        repair.outcome = step -> new RepairOutcome.RetryLater(Duration.ofHours(1));

        execute().writes().run();

        verify(store).insert(failed, RepairStatus.RETRIED, null, null, null, null, null);
        verify(store).retry(runId, NOW.plus(Duration.ofHours(1)));
    }

    @Test
    void aRunIsRetriedOnlyOnce() {
        repair.outcome = step -> new RepairOutcome.RetryLater(Duration.ofHours(1));
        when(store.hasRetried(runId)).thenReturn(true);

        execute().writes().run();

        verify(store).insert(failed, RepairStatus.NOT_REPAIRABLE, "failed-again", null,
                "It failed again after its one automatic retry", null, null);
        verify(store, never()).retry(any(), any());
    }

    @Test
    void nothingIsWrittenIfTheRunWasRetriedMeanwhile() {
        when(store.lockIfStillDead(failed)).thenReturn(false);

        execute().writes().run();

        verify(store).deadStep(runId, "fetch");
        verify(store).lockIfStillDead(failed);
        verifyNoMoreInteractions(store);
    }

    @Test
    void aStepThatIsNoLongerDeadIsNotExamined() {
        when(store.deadStep(runId, "fetch")).thenReturn(Optional.empty());

        execute().writes().run();

        assertThat(repair.examined).isEmpty();
    }

    @Test
    void aDeferralReachesTheEngine() {
        repair.outcome = step -> {
            throw new StepDeferredException("quota", Duration.ofHours(1));
        };

        assertThatThrownBy(this::execute).isInstanceOf(StepDeferredException.class);
    }
}
