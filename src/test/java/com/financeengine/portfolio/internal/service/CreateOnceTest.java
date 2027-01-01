package com.financeengine.portfolio.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.portfolio.api.NewSip;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.PortfolioEntryNotFoundException;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

/** A create request that is sent again makes no second entry. Made-up values. */
class CreateOnceTest {

    private static final UUID KEY = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 5);

    private final PortfolioStore store = mock(PortfolioStore.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final JdbcPortfolio portfolio = new JdbcPortfolio(store, mock(NavHistory.class), mock(Entries.class),
            mock(Refresh.class), mock(Valuation.class), mock(Today.class), transactions);

    @Test
    void aSipSentAgainWithItsKeyIsTheFirstOne() {
        Sip first = added(sip("1000", KEY));

        when(store.sip(first.id())).thenReturn(Optional.of(first));
        // the same number written differently is the same request
        Sip again = portfolio.addSip(sip("1000.00", KEY));

        assertThat(again).isEqualTo(first);
        verify(store, times(1)).insert(any(Sip.class));
    }

    @Test
    void theKeyIsReadAndKeptUnderTheWriterLockInTheInsertsTransaction() {
        portfolio.addSip(sip("1000", KEY));

        var order = inOrder(transactions, store);
        order.verify(transactions).getTransaction(any());
        order.verify(store).lockForWriting();
        order.verify(store).createRequest(KEY);
        order.verify(store).insert(any(Sip.class));
        order.verify(store).rememberRequest(any(), any(), any());
        order.verify(transactions).commit(any());
    }

    @Test
    void aKeyUsedForSomethingElseIsRefused() {
        added(sip("1000", KEY));

        assertThatThrownBy(() -> portfolio.addSip(sip("2000", KEY)))
                .isInstanceOf(PortfolioConflictException.class)
                .hasMessageContaining("different details")
                .hasMessageNotContaining("2000");
        assertThatThrownBy(() -> portfolio.addTransaction(entry(KEY)))
                .isInstanceOf(PortfolioConflictException.class);
        verify(store, times(1)).insert(any(Sip.class));
        verify(store, never()).insert(any(Transaction.class));
    }

    @Test
    void anotherKeyOrNoKeyMakesANewEntry() {
        portfolio.addSip(sip("1000", KEY));
        portfolio.addSip(sip("1000", UUID.randomUUID()));
        portfolio.addSip(sip("1000", null));
        portfolio.addSip(sip("1000", null));

        verify(store, times(4)).insert(any(Sip.class));
        verify(store, times(2)).rememberRequest(any(), any(), any());
    }

    @Test
    void aTransactionSentAgainIsTheFirstOneAndADeletedOneIsNotMadeAgain() {
        when(store.transaction(any())).thenAnswer(asked -> {
            var row = ArgumentCaptor.forClass(Transaction.class);
            verify(store).insert(row.capture());
            return Optional.of(row.getValue());
        });
        Transaction first = portfolio.addTransaction(entry(KEY));
        remembered(first.id());

        assertThat(portfolio.addTransaction(entry(KEY))).isEqualTo(first);
        verify(store, times(1)).insert(any(Transaction.class));

        when(store.transaction(first.id())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> portfolio.addTransaction(entry(KEY)))
                .isInstanceOf(PortfolioConflictException.class)
                .hasMessageContaining("deleted");
        verify(store, times(1)).insert(any(Transaction.class));
    }

    @Test
    void anEntryWithNoHistoryThatDoesNotExistIsNotFound() {
        assertThatThrownBy(() -> portfolio.changes(KEY)).isInstanceOf(PortfolioEntryNotFoundException.class);
    }

    private Sip added(NewSip entry) {
        Sip sip = portfolio.addSip(entry);
        remembered(sip.id());
        return sip;
    }

    /** Makes the stand-in answer as the database would, with what was just kept under the key. */
    private void remembered(UUID entryId) {
        var request = ArgumentCaptor.forClass(String.class);
        verify(store).rememberRequest(org.mockito.ArgumentMatchers.eq(KEY),
                org.mockito.ArgumentMatchers.eq(entryId), request.capture());
        when(store.createRequest(KEY))
                .thenReturn(Optional.of(new PortfolioStore.CreateRequest(entryId, request.getValue())));
    }

    private static NewSip sip(String amount, UUID key) {
        return new NewSip(101, new BigDecimal(amount), 5, DAY, null, key);
    }

    private static NewTransaction entry(UUID key) {
        return new NewTransaction(101, TransactionKind.BUY, DAY, new BigDecimal("5000"), null, key);
    }
}
