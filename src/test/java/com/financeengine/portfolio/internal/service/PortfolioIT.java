package com.financeengine.portfolio.internal.service;

import static com.financeengine.portfolio.internal.service.PortfolioTestData.date;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.HistoryPoint;
import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.api.NewSip;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.PortfolioEntryNotFoundException;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionChange;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import com.financeengine.portfolio.internal.service.PortfolioTestData.SettableClock;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** The portfolio over stored prices, with stamp duty off as in the hand-worked example. Made-up values. */
@DatabaseTest
@TestPropertySource(properties = "finance.portfolio.stamp-duty-percent=0")
@Import(PortfolioIT.Time.class)
class PortfolioIT {

    private static final int FUND = 101;
    private static final int OTHER = 102;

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
    private List<EventHandler> handlers;

    @Autowired
    private SettableClock clock;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @BeforeEach
    void seed() {
        clock.set("2023-01-01T06:00:00Z");
        PortfolioTestData.file(jdbc);
        PortfolioTestData.scheme(jdbc, FUND);
        PortfolioTestData.scheme(jdbc, OTHER);
        coverage("2021-01-01", "2023-01-01");
    }

    @Test
    void theHandWorkedExampleFromStoredPrices() {
        examplePrices();

        Transaction first = buy(FUND, "2021-01-01", "10000");
        Transaction second = buy(FUND, "2022-01-01", "10000");

        assertThat(first.status()).isEqualTo(TransactionStatus.ALLOTTED);
        assertThat(first.unitsSource()).isEqualTo(UnitsSource.NAV);
        assertThat(first.units()).isEqualByComparingTo("100.000");
        assertThat(second.units()).isEqualByComparingTo("80.000");
        FundSummary fund = portfolio.summary().funds().getFirst();
        assertThat(fund.units()).isEqualByComparingTo("180.000");
        assertThat(fund.navDate()).isEqualTo(date("2023-01-01"));
        for (Figures figures : List.of(fund.figures(), portfolio.summary().total())) {
            assertThat(figures.invested()).isEqualByComparingTo("20000");
            assertThat(figures.value()).isEqualByComparingTo("22464.00");
            assertThat(figures.gain()).isEqualByComparingTo("2464.00");
            assertThat(figures.xirrPercent()).isEqualByComparingTo("8.00");
            assertThat(figures.shortPeriod()).isFalse();
            assertThat(figures.pending()).isEqualByComparingTo("0");
        }
        assertThat(portfolio.history()).extracting(HistoryPoint::date, p -> p.invested().toPlainString(),
                        p -> p.value().toPlainString())
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(date("2021-01-01"), "10000.00", "10000.00"),
                        org.assertj.core.groups.Tuple.tuple(date("2022-01-01"), "20000.00", "22500.00"),
                        org.assertj.core.groups.Tuple.tuple(date("2023-01-01"), "20000.00", "22464.00"));
        assertThat(jdbc.sql("select scheme_code from marketdata.followed_scheme").query(Integer.class).list())
                .containsExactly(FUND);
        assertThat(jdbc.sql("select count(*) from engine.outbox").query(Integer.class).single()).isZero();
    }

    @Test
    void aSipMakesOneRowForEachMonthAndRepeatedEventsAddNothing() {
        clock.set("2022-03-31T06:00:00Z");
        price(FUND, "2022-01-31", "10");
        price(FUND, "2022-02-28", "20");
        price(FUND, "2022-03-31", "25");

        portfolio.addSip(sip("1000", 31, "2022-01-15", null));

        assertThat(portfolio.transactions()).extracting(Transaction::dueDate)
                .containsExactly(date("2022-01-31"), date("2022-02-28"), date("2022-03-31"));
        assertThat(allUnits()).containsExactly("100.000", "50.000", "40.000");
        List<Transaction> before = portfolio.transactions();

        deliverAll();
        deliverAll();

        assertThat(portfolio.transactions()).isEqualTo(before);
    }

    @Test
    void eachEventCreatesTheInstallmentsThatHaveFallenDue() {
        clock.set("2022-01-05T06:00:00Z");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        clock.set("2022-02-05T06:00:00Z");

        deliver("portfolio.allot");

        assertThat(portfolio.transactions()).hasSize(2);
    }

    @Test
    void theThreeConsumersListenForTheirEvents() {
        assertThat(handlers).filteredOn(h -> h.consumerName().startsWith("portfolio."))
                .extracting(EventHandler::consumerName, EventHandler::eventType, EventHandler::eventVersion)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("portfolio.allot", "marketdata.nav-updated", 1),
                        org.assertj.core.groups.Tuple.tuple("portfolio.reallot", "marketdata.nav-corrected", 1),
                        org.assertj.core.groups.Tuple.tuple(
                                "portfolio.allot-after-job", "marketdata.nav-job-finished", 1));
    }

    @Test
    void todayIsTheDateInIndia() {
        clock.set("2022-01-04T19:00:00Z");

        portfolio.addSip(sip("1000", 5, "2022-01-01", null));

        assertThat(portfolio.transactions()).extracting(Transaction::dueDate).containsExactly(date("2022-01-05"));
    }

    @Test
    void anIncompleteHistoryLeavesTheRowPendingUntilItIsFilled() {
        coverage("2022-06-01", "2023-01-01");
        price(FUND, "2022-01-03", "10");

        Transaction row = buy(FUND, "2022-01-01", "1000");

        assertThat(row.status()).isEqualTo(TransactionStatus.PENDING);
        assertThat(row.units()).isNull();
        Figures total = portfolio.summary().total();
        assertThat(total.invested()).isEqualByComparingTo("0");
        assertThat(total.value()).isEqualByComparingTo("0");
        assertThat(total.pending()).isEqualByComparingTo("1000");
        assertThat(portfolio.history()).isEmpty();

        jdbc.sql("update marketdata.followed_scheme set history_from = '2022-01-01'").update();
        deliver("portfolio.allot-after-job");

        assertThat(only().units()).isEqualByComparingTo("100.000");
        assertThat(only().navDate()).isEqualTo(date("2022-01-03"));
    }

    @Test
    void aSkippedRowStaysSkippedAndCountsNowhere() {
        clock.set("2022-02-10T06:00:00Z");
        price(FUND, "2022-01-05", "10");
        price(FUND, "2022-02-07", "10");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        UUID first = portfolio.transactions().getFirst().id();

        portfolio.updateTransaction(first, skip(true));
        deliverAll();

        assertThat(portfolio.transactions()).extracting(Transaction::status)
                .containsExactly(TransactionStatus.SKIPPED, TransactionStatus.ALLOTTED);
        assertThat(portfolio.summary().total().invested()).isEqualByComparingTo("1000");

        portfolio.updateTransaction(first, skip(false));

        assertThat(portfolio.summary().total().invested()).isEqualByComparingTo("2000");
    }

    @Test
    void enteredUnitsAreKeptThroughChangesAndCorrections() {
        examplePrices();
        Transaction row = buy(FUND, "2021-01-01", "10000");

        portfolio.updateTransaction(row.id(), new TransactionChange(null, null, new BigDecimal("99.1234"), null));
        price(FUND, "2021-01-01", "50");
        deliverAll();
        portfolio.updateTransaction(row.id(), new TransactionChange(null, new BigDecimal("12000"), null, null));

        assertThat(only().unitsSource()).isEqualTo(UnitsSource.ENTERED);
        assertThat(only().units()).isEqualByComparingTo("99.1234");
        assertThat(only().nav()).isNull();
        assertThat(only().amount()).isEqualByComparingTo("12000");
    }

    @Test
    void aCorrectedPriceRecalculatesUnitsFromIt() {
        examplePrices();
        buy(FUND, "2021-01-01", "10000");
        price(FUND, "2021-01-01", "80");

        deliver("portfolio.reallot");

        assertThat(only().nav()).isEqualByComparingTo("80");
        assertThat(only().units()).isEqualByComparingTo("125.000");
    }

    @Test
    void anEarlierPriceThatAppearsIsTakenInstead() {
        price(FUND, "2021-01-05", "100");
        buy(FUND, "2021-01-01", "10000");
        price(FUND, "2021-01-02", "50");

        deliver("portfolio.reallot");

        assertThat(only().navDate()).isEqualTo(date("2021-01-02"));
        assertThat(only().units()).isEqualByComparingTo("200.000");
    }

    @Test
    void aChangedAmountOrDateWorksOutUnitsAgain() {
        examplePrices();
        Transaction row = buy(FUND, "2021-01-01", "10000");

        portfolio.updateTransaction(row.id(), new TransactionChange(null, new BigDecimal("5000"), null, null));
        assertThat(only().units()).isEqualByComparingTo("50.000");

        portfolio.updateTransaction(row.id(), new TransactionChange(date("2022-01-01"), null, null, null));
        assertThat(only().units()).isEqualByComparingTo("40.000");
        assertThat(only().navDate()).isEqualTo(date("2022-01-01"));
    }

    @Test
    void correctingTheTradeDateOfAnInstallmentDoesNotBringTheMonthBack() {
        clock.set("2022-01-10T06:00:00Z");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));

        portfolio.updateTransaction(only().id(), new TransactionChange(date("2022-01-07"), null, null, null));
        deliverAll();

        assertThat(only().dueDate()).isEqualTo(date("2022-01-05"));
        assertThat(only().tradeDate()).isEqualTo(date("2022-01-07"));
    }

    @Test
    void aSellMayNotExceedTheUnitsHeldOnItsDate() {
        examplePrices();
        buy(FUND, "2021-01-01", "10000");
        buy(FUND, "2022-01-01", "10000");

        refusedAsConflict(() -> sell("2021-06-01", "1000", "100.001"));
        Transaction sold = sell("2022-06-01", "1000", "180");
        refusedAsConflict(() -> sell("2021-06-01", "10", "1"));
        refusedAsConflict(() -> portfolio.updateTransaction(
                sold.id(), new TransactionChange(null, null, new BigDecimal("180.001"), null)));

        assertThat(portfolio.transactions()).hasSize(3);
        assertThat(portfolio.summary().funds().getFirst().units()).isEqualByComparingTo("0");
        assertThat(portfolio.summary().total().withdrawn()).isEqualByComparingTo("1000");
    }

    @Test
    void aPurchaseThatASellNeedsCannotBeTakenAway() {
        examplePrices();
        Transaction bought = buy(FUND, "2021-01-01", "10000");
        sell("2021-06-01", "1000", "60");

        refusedAsConflict(() -> portfolio.deleteTransaction(bought.id()));
        refusedAsConflict(() -> portfolio.updateTransaction(bought.id(), skip(true)));
        refusedAsConflict(() -> portfolio.updateTransaction(
                bought.id(), new TransactionChange(date("2021-07-01"), null, null, null)));

        assertThat(portfolio.transactions()).extracting(Transaction::status)
                .containsOnly(TransactionStatus.ALLOTTED);
    }

    @Test
    void onlyARowWithoutASipCanBeDeleted() {
        clock.set("2022-01-10T06:00:00Z");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        refusedAsConflict(() -> portfolio.deleteTransaction(only().id()));
        Transaction lump = buy(FUND, "2022-01-06", "500");

        portfolio.deleteTransaction(lump.id());

        assertThat(portfolio.transactions()).hasSize(1);
        assertThatThrownBy(() -> portfolio.deleteTransaction(lump.id()))
                .isInstanceOf(PortfolioEntryNotFoundException.class);
    }

    @Test
    void aNewAmountAppliesFromTodayOnly() {
        clock.set("2022-01-10T06:00:00Z");
        Sip sip = portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        clock.set("2022-03-05T06:00:00Z");

        Sip changed = portfolio.updateSip(sip.id(), new BigDecimal("2000"), null);

        assertThat(changed.amount()).isEqualByComparingTo("2000");
        assertThat(portfolio.transactions()).extracting(t -> t.amount().toPlainString())
                .containsExactly("1000", "1000", "2000");
    }

    @Test
    void reopeningAnEndedSipDoesNotCreateTheMonthsItWasEnded() {
        clock.set("2022-04-10T06:00:00Z");
        Sip sip = portfolio.addSip(sip("1000", 5, "2022-01-01", "2022-01-31"));

        portfolio.updateSip(sip.id(), new BigDecimal("1000"), null);
        deliverAll();

        assertThat(portfolio.transactions()).extracting(Transaction::status).containsExactly(
                TransactionStatus.PENDING, TransactionStatus.SKIPPED, TransactionStatus.SKIPPED,
                TransactionStatus.SKIPPED);
    }

    @Test
    void aFundWithUnitsButNoPriceHasNoValue() {
        portfolio.addTransaction(new NewTransaction(
                FUND, TransactionKind.BUY, date("2022-01-01"), new BigDecimal("1000"), new BigDecimal("10")));

        Figures total = portfolio.summary().total();

        assertThat(total.invested()).isEqualByComparingTo("1000");
        assertThat(total.value()).isNull();
        assertThat(total.gain()).isNull();
        assertThat(total.xirrPercent()).isNull();
    }

    @Test
    void theGraphLeavesOutDatesWithoutARecentPriceForEveryHeldFund() {
        price(FUND, "2022-01-03", "10");
        price(FUND, "2022-02-01", "11");
        price(FUND, "2022-02-02", "12");
        price(OTHER, "2022-02-01", "20");
        buy(FUND, "2022-01-03", "1000");
        portfolio.addTransaction(new NewTransaction(
                OTHER, TransactionKind.BUY, date("2022-01-03"), new BigDecimal("500"), new BigDecimal("10")));

        assertThat(portfolio.history()).extracting(HistoryPoint::date)
                .containsExactly(date("2022-02-01"), date("2022-02-02"));
        assertThat(portfolio.history().getLast().value()).isEqualByComparingTo("1400");
    }

    @Test
    void unacceptableValuesAreRefused() {
        for (String amount : new String[] {"0", "-1", "1.001", "1000000000"}) {
            refusedAsInvalid(() -> buy(FUND, "2022-01-01", amount));
            refusedAsInvalid(() -> portfolio.addSip(sip(amount, 5, "2022-01-01", null)));
        }
        for (String units : new String[] {"0", "-1", "1.00001"}) {
            refusedAsInvalid(() -> sell("2022-01-01", "10", units));
        }
        refusedAsInvalid(() -> sell("2022-01-01", "10", null));
        refusedAsInvalid(() -> buy(FUND, "2023-01-02", "10"));
        refusedAsInvalid(() -> buy(999, "2022-01-01", "10"));
        refusedAsInvalid(() -> portfolio.addSip(sip("10", 0, "2022-01-01", null)));
        refusedAsInvalid(() -> portfolio.addSip(sip("10", 32, "2022-01-01", null)));
        refusedAsInvalid(() -> portfolio.addSip(sip("10", 5, "2022-02-01", "2022-01-01")));
        assertThatThrownBy(() -> portfolio.updateSip(UUID.randomUUID(), BigDecimal.TEN, null))
                .isInstanceOf(PortfolioEntryNotFoundException.class);
        assertThatThrownBy(() -> portfolio.updateTransaction(UUID.randomUUID(), skip(true)))
                .isInstanceOf(PortfolioEntryNotFoundException.class);
        assertThat(portfolio.transactions()).isEmpty();
        assertThat(portfolio.sips()).isEmpty();
    }

    @Test
    void aDateBeforeTheEarliestIsRefused() {
        refusedAsInvalid(() -> portfolio.addSip(sip("10", 5, "1994-12-31", null)));
        refusedAsInvalid(() -> portfolio.addSip(sip("10", 5, "0202-01-01", null)));
        refusedAsInvalid(() -> buy(FUND, "1994-12-31", "10"));
        Transaction row = buy(FUND, "1995-01-01", "10");
        refusedAsInvalid(() -> portfolio.updateTransaction(
                row.id(), new TransactionChange(date("1994-12-31"), null, null, null)));

        assertThat(only().tradeDate()).isEqualTo(date("1995-01-01"));
        assertThat(portfolio.sips()).isEmpty();
    }

    @Test
    void unitsHaveAnUpperLimit() {
        refusedAsInvalid(() -> portfolio.addTransaction(new NewTransaction(FUND, TransactionKind.BUY,
                date("2022-01-01"), BigDecimal.TEN, new BigDecimal("1000000000"))));
        refusedAsInvalid(() -> sell("2022-01-01", "10", "1E+100000"));
        Transaction row = portfolio.addTransaction(new NewTransaction(FUND, TransactionKind.BUY,
                date("2022-01-01"), BigDecimal.TEN, new BigDecimal("999999999.9999")));
        refusedAsInvalid(() -> portfolio.updateTransaction(
                row.id(), new TransactionChange(null, null, new BigDecimal("1000000000"), null)));

        assertThat(only().units()).isEqualByComparingTo("999999999.9999");
    }

    @Test
    void aFullySoldFundWithoutAPriceIsWorthNothing() {
        portfolio.addTransaction(new NewTransaction(
                OTHER, TransactionKind.BUY, date("2022-01-01"), new BigDecimal("1000"), BigDecimal.TEN));
        portfolio.addTransaction(new NewTransaction(
                OTHER, TransactionKind.SELL, date("2022-06-01"), new BigDecimal("1200"), BigDecimal.TEN));
        price(FUND, "2022-01-01", "100");
        price(FUND, "2023-01-01", "110");
        buy(FUND, "2022-01-01", "1000");

        FundSummary sold = portfolio.summary().funds().getLast();
        Figures total = portfolio.summary().total();

        assertThat(sold.navDate()).isNull();
        assertThat(sold.figures().value()).isEqualByComparingTo("0");
        assertThat(sold.figures().gain()).isEqualByComparingTo("200");
        assertThat(sold.figures().xirrPercent()).isNotNull();
        assertThat(total.value()).isEqualByComparingTo("1100");
        assertThat(total.gain()).isEqualByComparingTo("300");
        assertThat(total.xirrPercent()).isNotNull();
    }

    @Test
    void aCorrectionStillAppliesAfterTheHistoryBecomesUncertain() {
        examplePrices();
        buy(FUND, "2021-01-01", "10000");
        coverage("2022-06-01", "2023-01-01");
        jdbc.sql("update marketdata.followed_scheme set history_from = null").update();
        price(FUND, "2021-01-01", "80");

        deliver("portfolio.reallot");

        assertThat(only().status()).isEqualTo(TransactionStatus.ALLOTTED);
        assertThat(only().units()).isEqualByComparingTo("125.000");
    }

    @Test
    void aSellAlreadyShortDoesNotBlockAChangeThatLeavesItNoWorse() {
        Transaction sold = shortSell();

        Transaction later = buy(FUND, "2022-01-01", "1250");
        portfolio.updateTransaction(later.id(), new TransactionChange(null, new BigDecimal("2500"), null, null));
        portfolio.updateTransaction(sold.id(), new TransactionChange(null, new BigDecimal("900"), null, null));
        portfolio.updateTransaction(sold.id(), units("90"));
        buy(FUND, "2021-02-01", "625");

        assertThat(portfolio.transactions()).hasSize(4);
    }

    @Test
    void aSellAlreadyShortMayNotBeMadeShorter() {
        Transaction sold = shortSell();
        Transaction bought = portfolio.transactions().getFirst();

        refusedAsConflict(() -> portfolio.updateTransaction(sold.id(), units("100.001")));
        refusedAsConflict(() -> sell("2021-03-01", "10", "1"));
        refusedAsConflict(() -> sell("2021-07-01", "10", "1"));
        refusedAsConflict(() -> portfolio.deleteTransaction(bought.id()));

        assertThat(portfolio.transactions()).hasSize(2);
    }

    @Test
    void anEarlierEndDateKeepsTheRowsAlreadyMade() {
        clock.set("2022-03-10T06:00:00Z");
        Sip sip = portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        List<Transaction> before = portfolio.transactions();

        portfolio.updateSip(sip.id(), new BigDecimal("1000"), date("2022-01-31"));
        clock.set("2022-05-10T06:00:00Z");
        deliverAll();

        assertThat(before).hasSize(3);
        assertThat(portfolio.transactions()).isEqualTo(before);
    }

    @Test
    void aCorrectedPriceFlagsTheSellItLeavesShort() {
        Transaction sold = shortSell();

        assertThat(portfolio.summary().funds().getFirst().shortSells()).containsExactly(sold.id());
    }

    @Test
    void aFailedPaymentStaysOutThroughLaterRefreshesAndAConfirmedOneCounts() {
        examplePrices();
        price(FUND, "2022-01-05", "125.0000");
        clock.set("2022-01-10T06:00:00Z");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        UUID row = only().id();

        portfolio.updateTransaction(row, new TransactionChange(null, null, null, null, PaymentStatus.FAILED));
        deliverAll();

        assertThat(only().payment()).isEqualTo(PaymentStatus.FAILED);
        assertThat(portfolio.summary().total().invested()).isEqualByComparingTo("0");

        portfolio.updateTransaction(row, new TransactionChange(null, null, null, null, PaymentStatus.CONFIRMED));

        assertThat(only().status()).isEqualTo(TransactionStatus.ALLOTTED);
        assertThat(only().payment()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(portfolio.summary().total().invested()).isEqualByComparingTo("1000");
    }

    @Test
    void refusingAFailedPaymentThatASellNeedsSaysWhatToDoFirst() {
        examplePrices();
        price(FUND, "2022-01-05", "125.0000");
        clock.set("2022-01-10T06:00:00Z");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        UUID row = only().id();
        sell("2022-01-07", "1000", "8");

        for (TransactionChange change : new TransactionChange[] {
            new TransactionChange(null, null, null, null, PaymentStatus.FAILED), skip(true)}) {
            assertThatThrownBy(() -> portfolio.updateTransaction(row, change))
                    .isInstanceOf(PortfolioConflictException.class)
                    .hasMessageContaining("Correct or delete that sell first");
        }
        assertThat(portfolio.transactions().getFirst().status()).isEqualTo(TransactionStatus.ALLOTTED);
    }

    @Test
    void confirmingTheUnconfirmedPaymentsIsAllOrNothing() {
        examplePrices();
        price(FUND, "2022-01-05", "125.0000");
        price(FUND, "2022-02-05", "125.0000");
        clock.set("2022-02-10T06:00:00Z");
        portfolio.addSip(sip("1000", 5, "2022-01-01", null));
        List<UUID> rows = portfolio.summary().unconfirmed().ids();
        assertThat(rows).hasSize(2);
        portfolio.updateTransaction(rows.getLast(),
                new TransactionChange(null, null, null, null, PaymentStatus.FAILED));

        refusedAsConflict(() -> portfolio.confirmPayments(rows));
        assertThat(portfolio.transactions().getFirst().payment()).isNull();

        portfolio.confirmPayments(List.of(rows.getFirst()));

        assertThat(portfolio.transactions().getFirst().payment()).isEqualTo(PaymentStatus.CONFIRMED);
        assertThat(portfolio.summary().unconfirmed().count()).isZero();
        assertThat(portfolio.summary().total().invested()).isEqualByComparingTo("1000");
    }

    /** A sell of all 100 units, left 20 short when the price is then corrected. */
    private Transaction shortSell() {
        examplePrices();
        buy(FUND, "2021-01-01", "10000");
        Transaction sold = sell("2021-06-01", "1000", "100");
        price(FUND, "2021-01-01", "125");
        deliver("portfolio.reallot");
        return sold;
    }

    private static TransactionChange units(String units) {
        return new TransactionChange(null, null, new BigDecimal(units), null);
    }

    private void examplePrices() {
        price(FUND, "2021-01-01", "100.0000");
        price(FUND, "2022-01-01", "125.0000");
        price(FUND, "2023-01-01", "124.8000");
    }

    private void price(int code, String date, String nav) {
        PortfolioTestData.price(jdbc, code, date, nav);
    }

    private void coverage(String fullFrom, String through) {
        PortfolioTestData.coverage(jdbc, fullFrom, through);
    }

    private Transaction buy(int code, String date, String amount) {
        return portfolio.addTransaction(
                new NewTransaction(code, TransactionKind.BUY, date(date), new BigDecimal(amount), null));
    }

    private Transaction sell(String date, String amount, String units) {
        return portfolio.addTransaction(new NewTransaction(FUND, TransactionKind.SELL, date(date),
                new BigDecimal(amount), units == null ? null : new BigDecimal(units)));
    }

    private static NewSip sip(String amount, int day, String start, String end) {
        LocalDate endDate = end == null ? null : date(end);
        return new NewSip(FUND, new BigDecimal(amount), day, date(start), endDate);
    }

    private static TransactionChange skip(boolean skipped) {
        return new TransactionChange(null, null, null, skipped);
    }

    private Transaction only() {
        assertThat(portfolio.transactions()).hasSize(1);
        return portfolio.transactions().getFirst();
    }

    private List<String> allUnits() {
        return portfolio.transactions().stream().map(t -> t.units().toPlainString()).toList();
    }

    private void deliverAll() {
        List.of("portfolio.allot", "portfolio.reallot", "portfolio.allot-after-job").forEach(this::deliver);
    }

    // The payload is ignored, so any will do.
    private void deliver(String consumer) {
        EventHandler handler = handlers.stream().filter(h -> h.consumerName().equals(consumer)).findFirst()
                .orElseThrow();
        Event event = new Event(UUID.randomUUID(), handler.eventType(), 1, "abc", "{}", "trace", Instant.EPOCH);
        transaction.executeWithoutResult(status -> handler.handle(event));
    }

    private static void refusedAsInvalid(Runnable request) {
        assertThatThrownBy(request::run).isInstanceOf(InvalidPortfolioEntryException.class);
    }

    private static void refusedAsConflict(Runnable request) {
        assertThatThrownBy(request::run).isInstanceOf(PortfolioConflictException.class);
    }
}
