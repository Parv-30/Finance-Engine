package com.financeengine.portfolio.internal.service;

import static com.financeengine.portfolio.api.PaymentStatus.CONFIRMED;
import static com.financeengine.portfolio.api.PaymentStatus.FAILED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.PortfolioEntryNotFoundException;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

/** Confirming several SIP payments at once. Made-up values. */
class PaymentConfirmTest {

    private static final LocalDate DUE = LocalDate.of(2026, 11, 5);

    private final PortfolioStore store = mock(PortfolioStore.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final JdbcPortfolio portfolio = new JdbcPortfolio(store, mock(NavHistory.class), mock(Entries.class),
            mock(Refresh.class), mock(Valuation.class), mock(Today.class), transactions);

    @Test
    void confirmsEachNamedPaymentUnderTheWriterLockInOneTransaction() {
        Transaction first = stored(sipRow(TransactionStatus.ALLOTTED, null));
        Transaction second = stored(sipRow(TransactionStatus.ALLOTTED, null));

        portfolio.confirmPayments(List.of(first.id(), second.id(), first.id()));

        var saved = ArgumentCaptor.forClass(Transaction.class);
        var order = inOrder(transactions, store);
        order.verify(transactions).getTransaction(any());
        order.verify(store).lockForWriting();
        order.verify(store, org.mockito.Mockito.times(2)).save(saved.capture());
        order.verify(transactions).commit(any());
        assertThat(saved.getAllValues()).extracting(Transaction::id).containsExactly(first.id(), second.id());
        assertThat(saved.getAllValues()).allSatisfy(row -> {
            assertThat(row.payment()).isEqualTo(CONFIRMED);
            assertThat(row.units()).isEqualByComparingTo("50");
        });
    }

    @Test
    void aPaymentAlreadyConfirmedIsLeftAsItIs() {
        Transaction confirmed = stored(sipRow(TransactionStatus.ALLOTTED, CONFIRMED));

        portfolio.confirmPayments(List.of(confirmed.id()));

        verify(store, never()).save(any(Transaction.class));
    }

    @Test
    void oneUnacceptablePaymentRefusesThemAll() {
        Transaction good = stored(sipRow(TransactionStatus.ALLOTTED, null));
        List<Transaction> bad = new ArrayList<>();
        bad.add(stored(sipRow(TransactionStatus.SKIPPED, FAILED)));
        bad.add(stored(sipRow(TransactionStatus.SKIPPED, null)));

        for (Transaction row : bad) {
            assertThatThrownBy(() -> portfolio.confirmPayments(List.of(good.id(), row.id())))
                    .isInstanceOf(PortfolioConflictException.class)
                    .hasMessageContaining("failed or was skipped");
        }
        Transaction oneTime = stored(new Transaction(UUID.randomUUID(), null, null, 101, TransactionKind.BUY, DUE,
                new BigDecimal("5000"), TransactionStatus.ALLOTTED, new BigDecimal("50"), UnitsSource.ENTERED,
                null, null, null));
        assertThatThrownBy(() -> portfolio.confirmPayments(List.of(good.id(), oneTime.id())))
                .isInstanceOf(InvalidPortfolioEntryException.class);
        assertThatThrownBy(() -> portfolio.confirmPayments(List.of(good.id(), UUID.randomUUID())))
                .isInstanceOf(PortfolioEntryNotFoundException.class);

        verify(store, never()).save(any(Transaction.class));
        verify(transactions, never()).commit(any());
    }

    private Transaction stored(Transaction row) {
        when(store.transaction(row.id())).thenReturn(Optional.of(row));
        return row;
    }

    private static Transaction sipRow(TransactionStatus status, PaymentStatus payment) {
        boolean counted = status == TransactionStatus.ALLOTTED;
        return new Transaction(UUID.randomUUID(), UUID.randomUUID(), DUE, 101, TransactionKind.BUY, DUE,
                new BigDecimal("5000"), status, counted ? new BigDecimal("50") : null,
                counted ? UnitsSource.NAV : null, counted ? new BigDecimal("100") : null, counted ? DUE : null,
                payment);
    }
}
