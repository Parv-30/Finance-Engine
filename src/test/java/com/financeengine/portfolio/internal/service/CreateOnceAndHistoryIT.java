package com.financeengine.portfolio.internal.service;

import static com.financeengine.portfolio.internal.service.PortfolioTestData.date;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.financeengine.portfolio.api.ChangeAction;
import com.financeengine.portfolio.api.EntryChange;
import com.financeengine.portfolio.api.NewSip;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionChange;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.internal.service.PortfolioTestData.SettableClock;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Keys of create requests and the change history, as the database keeps them. Made-up values. */
@DatabaseTest
@Import(CreateOnceAndHistoryIT.Time.class)
class CreateOnceAndHistoryIT {

    private static final int FUND = 101;

    @TestConfiguration(proxyBeanMethods = false)
    static class Time {

        @Bean
        @Primary
        SettableClock testClock() {
            return new SettableClock();
        }
    }

    @Autowired
    private Portfolio portfolio;

    @Autowired
    private Refresh refresh;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private SettableClock clock;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        clock.set("2023-01-01T06:00:00Z");
        PortfolioTestData.file(jdbc);
        PortfolioTestData.scheme(jdbc, FUND);
        PortfolioTestData.coverage(jdbc, "2021-01-01", "2023-01-01");
        PortfolioTestData.price(jdbc, FUND, "2022-01-03", "100");
    }

    @Test
    void aKeySentAgainMakesNothingAndRecordsNothing() {
        UUID key = UUID.randomUUID();
        Transaction first = portfolio.addTransaction(buy("1000", key));
        int recorded = count("change_log");

        assertThat(portfolio.addTransaction(buy("1000.00", key))).isEqualTo(first);
        assertThatThrownBy(() -> portfolio.addTransaction(buy("2000", key)))
                .isInstanceOf(PortfolioConflictException.class);
        assertThat(count("txn")).isEqualTo(1);
        assertThat(count("change_log")).isEqualTo(recorded);

        portfolio.addTransaction(buy("1000", UUID.randomUUID()));
        assertThat(count("txn")).isEqualTo(2);
    }

    @Test
    void oneKeySentAtOnceMakesOneSip() {
        NewSip sip = new NewSip(FUND, new BigDecimal("1000"), 3, date("2022-01-01"), date("2022-01-31"),
                UUID.randomUUID());

        List<Sip> answers = IntStream.range(0, 8)
                .mapToObj(i -> CompletableFuture.supplyAsync(() -> portfolio.addSip(sip)))
                .toList().stream().map(CompletableFuture::join).toList();

        assertThat(answers).containsOnly(answers.getFirst());
        assertThat(count("sip")).isEqualTo(1);
        assertThat(count("txn")).isEqualTo(1);
    }

    @Test
    void addingChangingAndDeletingAreRecordedWithTheClocksTime() {
        Transaction row = portfolio.addTransaction(buy("1000", null));
        clock.set("2023-01-02T07:00:00Z");
        portfolio.updateTransaction(row.id(), new TransactionChange(null, new BigDecimal("2000"), null, null));
        portfolio.deleteTransaction(row.id());

        List<EntryChange> changes = portfolio.changes(row.id());

        assertThat(changes).extracting(EntryChange::action, EntryChange::automatic).containsExactly(
                tuple(ChangeAction.CREATED, false), tuple(ChangeAction.CHANGED, true),
                tuple(ChangeAction.CHANGED, false), tuple(ChangeAction.CHANGED, true),
                tuple(ChangeAction.DELETED, false));
        assertThat(changes.getFirst().before()).isNull();
        assertThat(changes.getFirst().changedAt()).isEqualTo(Instant.parse("2023-01-01T06:00:00Z"));
        assertThat(changes.get(2).before()).containsEntry("amount", "1000").containsEntry("status", "ALLOTTED");
        assertThat(changes.get(2).after()).containsEntry("amount", "2000").containsEntry("units", null);
        assertThat(changes.getLast().after()).isNull();
        assertThat(changes.getLast().changedAt()).isEqualTo(Instant.parse("2023-01-02T07:00:00Z"));
    }

    @Test
    void sipChangesSkipsPaymentAnswersAndConfirmingAllAreRecorded() {
        Sip sip = portfolio.addSip(new NewSip(FUND, new BigDecimal("1000"), 3, date("2022-01-01"),
                date("2022-03-31")));
        List<UUID> rows = portfolio.transactions().stream().map(Transaction::id).toList();

        portfolio.updateSip(sip.id(), new BigDecimal("1500"), date("2022-03-31"));
        portfolio.updateTransaction(rows.get(0), new TransactionChange(null, null, null, true));
        portfolio.updateTransaction(rows.get(1),
                new TransactionChange(null, null, null, null, PaymentStatus.FAILED));
        portfolio.confirmPayments(List.of(rows.get(2)));

        assertThat(portfolio.changes(sip.id())).extracting(EntryChange::action)
                .containsExactly(ChangeAction.CREATED, ChangeAction.CHANGED);
        assertThat(portfolio.changes(rows.get(0)).getLast().after()).containsEntry("status", "SKIPPED");
        assertThat(portfolio.changes(rows.get(1)).getLast().after()).containsEntry("payment", "FAILED");
        assertThat(portfolio.changes(rows.get(2)).getLast().after()).containsEntry("payment", "CONFIRMED");
        assertThat(portfolio.changes(rows.get(0)).getFirst().automatic()).isTrue();
    }

    @Test
    void theSameNumberWrittenWithOtherDecimalsIsNotAChange() {
        Transaction row = portfolio.addTransaction(buy("1000", null));
        Sip sip = portfolio.addSip(new NewSip(FUND, new BigDecimal("1000"), 3, date("2022-01-01"),
                date("2022-01-31")));
        int recorded = count("change_log");

        portfolio.updateTransaction(row.id(), new TransactionChange(null, new BigDecimal("1000.00"), null, null));
        portfolio.updateSip(sip.id(), new BigDecimal("1000.00"), date("2022-01-31"));

        assertThat(count("change_log")).isEqualTo(recorded);
    }

    @Test
    void aCorrectedPriceIsRecordedAsTheAppsChange() {
        Transaction row = portfolio.addTransaction(buy("1000", null));
        PortfolioTestData.price(jdbc, FUND, "2022-01-03", "125");

        transaction.executeWithoutResult(status -> refresh.run());
        transaction.executeWithoutResult(status -> refresh.run());

        EntryChange last = portfolio.changes(row.id()).getLast();
        assertThat(last.automatic()).isTrue();
        assertThat(new BigDecimal(last.before().get("nav"))).isEqualByComparingTo("100");
        assertThat(new BigDecimal(last.after().get("nav"))).isEqualByComparingTo("125");
        assertThat(portfolio.changes(row.id())).hasSize(3);
    }

    @Test
    void aRefusedChangeRecordsNothingAndKeepsNoKey() {
        UUID key = UUID.randomUUID();

        assertThatThrownBy(() -> portfolio.addTransaction(new NewTransaction(FUND, TransactionKind.SELL,
                date("2022-01-03"), new BigDecimal("1000"), new BigDecimal("5"), key)))
                .isInstanceOf(PortfolioConflictException.class);

        assertThat(count("change_log")).isZero();
        assertThat(count("create_request")).isZero();
    }

    @Test
    void theDatabaseRefusesToAlterTheHistory() {
        portfolio.addTransaction(buy("1000", null));

        assertThatThrownBy(() -> jdbc.sql("update portfolio.change_log set automatic = true").update())
                .hasMessageContaining("append-only");
        assertThatThrownBy(() -> jdbc.sql("delete from portfolio.change_log").update())
                .hasMessageContaining("append-only");
    }

    private static NewTransaction buy(String amount, UUID key) {
        return new NewTransaction(FUND, TransactionKind.BUY, date("2022-01-03"), new BigDecimal(amount), null, key);
    }

    private int count(String table) {
        return jdbc.sql("select count(*) from portfolio." + table).query(Integer.class).single();
    }
}
