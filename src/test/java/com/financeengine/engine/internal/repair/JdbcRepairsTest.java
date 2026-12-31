package com.financeengine.engine.internal.repair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.financeengine.engine.api.RepairNotFoundException;
import com.financeengine.engine.api.RepairNotOpenException;
import com.financeengine.engine.api.RepairStatus;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

class JdbcRepairsTest {

    private static final Instant NOW = Instant.parse("2026-12-31T10:00:00Z");

    private final UUID id = UUID.randomUUID();
    private final UUID runId = UUID.randomUUID();

    private final RepairStore store = mock(RepairStore.class);
    private final StepRepairs stepRepairs = mock(StepRepairs.class);
    private final FakeStepRepair repair = new FakeStepRepair("test.public");
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final TransactionStatus transaction = mock(TransactionStatus.class);
    private final JdbcRepairs repairs =
            new JdbcRepairs(store, stepRepairs, transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void aProposal() {
        when(transactions.getTransaction(any())).thenReturn(transaction);
        when(stepRepairs.of("test.public")).thenReturn(Optional.of(repair));
        when(store.runOf(id)).thenReturn(Optional.of(runId));
        when(store.decide(id, RepairStatus.APPLIED, NOW))
                .thenReturn(Optional.of(new RepairStore.Decided("test.public", "{}")));
        when(store.decide(id, RepairStatus.REJECTED, NOW))
                .thenReturn(Optional.of(new RepairStore.Decided("test.public", "{}")));
    }

    @Test
    void approvalAppliesThePatchAndRetriesTheRunInOneTransaction() {
        repairs.approve(id);

        assertThat(repair.applied).containsExactly(id + " {}");
        InOrder order = inOrder(store, transactions);
        order.verify(transactions).getTransaction(any());
        order.verify(store).lockRun(runId);
        order.verify(store).decide(id, RepairStatus.APPLIED, NOW);
        order.verify(store).retry(runId, NOW);
        order.verify(transactions).commit(transaction);
    }

    @Test
    void aPatchThatCannotBeAppliedUndoesTheApproval() {
        repair.write = () -> {
            throw new IllegalStateException("cannot");
        };

        assertThatThrownBy(() -> repairs.approve(id)).hasMessage("cannot");

        verify(transactions).rollback(transaction);
        verify(transactions, never()).commit(any());
        verify(store, never()).retry(any(), any());
    }

    @Test
    void rejectionChangesNothingElse() {
        repairs.reject(id);

        verify(store).decide(id, RepairStatus.REJECTED, NOW);
        verify(store, never()).retry(any(), any());
        assertThat(repair.applied).isEmpty();
    }

    @Test
    void anUnknownRepairCannotBeDecided() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> repairs.approve(unknown)).isInstanceOf(RepairNotFoundException.class);
        assertThatThrownBy(() -> repairs.reject(unknown)).isInstanceOf(RepairNotFoundException.class);
    }

    @Test
    void onlyAProposalCanBeDecided() {
        when(store.decide(any(), any(), any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> repairs.approve(id)).isInstanceOf(RepairNotOpenException.class);
        assertThatThrownBy(() -> repairs.reject(id)).isInstanceOf(RepairNotOpenException.class);
        assertThat(repair.applied).isEmpty();
    }
}
