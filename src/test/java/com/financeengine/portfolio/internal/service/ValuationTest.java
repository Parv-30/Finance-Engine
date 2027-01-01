package com.financeengine.portfolio.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.portfolio.api.HistoryPoint;
import com.financeengine.portfolio.api.NoReturnReason;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import com.financeengine.portfolio.internal.config.PortfolioProperties;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Made-up SIP of 5,000 on day 24, the purchases allotted a day or two later. */
class ValuationTest {

    private static final int FUND = 101;
    private static final int OTHER = 102;

    private final PortfolioStore store = mock(PortfolioStore.class);
    private final NavHistory navs = mock(NavHistory.class);
    private final Today today = mock(Today.class);
    private final PortfolioProperties properties = mock(PortfolioProperties.class);

    @Test
    void datesXirrByAllotmentAndTheGraphByTradeDate() {
        when(properties.allotmentMaxDays()).thenReturn(10);
        when(today.date()).thenReturn(date("2026-12-24"));
        when(store.transactions()).thenReturn(List.of(
                bought("2026-10-24", "2026-10-26"), bought("2026-11-24", "2026-11-25")));
        NavPoint latest = point("2026-12-23", "101");
        when(navs.latest(FUND)).thenReturn(Optional.of(latest));
        when(navs.series(FUND, date("2026-10-14"), date("2026-12-24"))).thenReturn(List.of(
                point("2026-10-23", "99"), point("2026-10-24", "99"), point("2026-10-26", "100"), latest));
        Valuation valuation = new Valuation(store, navs, today, properties);

        assertThat(valuation.summary().total().xirrPercent()).isEqualByComparingTo("8.81");
        assertThat(valuation.history()).extracting(HistoryPoint::date)
                .containsExactly(date("2026-10-24"), date("2026-10-26"), date("2026-12-23"));
    }

    @Test
    void flagsASellThatNoLongerHasEnoughUnitsBehindIt() {
        when(properties.allotmentMaxDays()).thenReturn(10);
        when(today.date()).thenReturn(date("2026-12-24"));
        // a corrected price left 50 units where 60 were later sold
        Transaction sold = new Transaction(UUID.randomUUID(), null, null, FUND, TransactionKind.SELL,
                date("2026-11-24"), new BigDecimal("6000"), TransactionStatus.ALLOTTED, new BigDecimal("60"),
                UnitsSource.ENTERED, null, null, null);
        when(store.transactions()).thenReturn(List.of(bought("2026-10-24", "2026-10-26"), sold));
        when(navs.latest(FUND)).thenReturn(Optional.of(point("2026-12-23", "101")));
        Valuation valuation = new Valuation(store, navs, today, properties);

        assertThat(valuation.summary().funds().getFirst().shortSells()).containsExactly(sold.id());
    }

    @Test
    void saysThatAMissingPriceIsWhyThereIsNoReturn() {
        when(properties.allotmentMaxDays()).thenReturn(10);
        when(store.transactions()).thenReturn(List.of(bought("2026-10-24", "2026-10-26")));
        when(navs.latest(FUND)).thenReturn(Optional.empty());

        var summary = new Valuation(store, navs, today, properties).summary();

        assertThat(summary.total().xirrReason()).isEqualTo(NoReturnReason.NO_PRICE);
        assertThat(summary.funds().getFirst().shortSells()).isEmpty();
    }

    @Test
    void valuesEveryHeldFundOnOneDateForTheCombinedReturn() {
        // on 2023-01-01, 365 days after both buys: 22,000 for 20,000 is 10%
        NavPoint common = point("2023-01-01", "110");
        twoFunds(List.of(common, point("2023-01-08", "130")), List.of(common));
        Valuation valuation = new Valuation(store, navs, today, properties);

        var summary = valuation.summary();

        assertThat(summary.total().xirrPercent()).isEqualByComparingTo("10.00");
        assertThat(summary.total().value()).isEqualByComparingTo("24000.00");
        assertThat(summary.total().gain()).isEqualByComparingTo("4000.00");
        assertThat(summary.funds().getLast().figures().xirrPercent()).isEqualByComparingTo("10.00");
        assertThat(summary.funds().getFirst().figures().value()).isEqualByComparingTo("13000.00");
    }

    @Test
    void showsNoCombinedReturnWhenOneFundsPriceIsTooFarBehind() {
        twoFunds(List.of(point("2023-01-12", "130")), List.of(point("2023-01-01", "110")));

        var summary = new Valuation(store, navs, today, properties).summary();

        assertThat(summary.total().xirrPercent()).isNull();
        assertThat(summary.total().xirrReason()).isEqualTo(NoReturnReason.NO_COMMON_DATE);
        assertThat(summary.total().value()).isEqualByComparingTo("24000.00");
        assertThat(summary.funds()).allSatisfy(fund -> assertThat(fund.figures().xirrPercent()).isNotNull());
    }

    @Test
    void acceptsADateExactlyTheLimitBehindTheNewestPrice() {
        twoFunds(List.of(point("2023-01-01", "110"), point("2023-01-11", "130")),
                List.of(point("2023-01-01", "110")));

        var total = new Valuation(store, navs, today, properties).summary().total();

        assertThat(total.xirrPercent()).isEqualByComparingTo("10.00");
    }

    @Test
    void showsNoCombinedReturnWhenMoneyMovedAfterTheSharedDate() {
        NavPoint common = point("2023-01-01", "110");
        twoFunds(List.of(common, point("2023-01-08", "130")), List.of(common));
        when(store.transactions()).thenReturn(List.of(
                entered(FUND, TransactionKind.BUY, "2022-01-01", "10000"),
                entered(OTHER, TransactionKind.BUY, "2022-01-01", "10000"),
                entered(FUND, TransactionKind.BUY, "2023-01-05", "12000")));

        var total = new Valuation(store, navs, today, properties).summary().total();

        assertThat(total.xirrPercent()).isNull();
        assertThat(total.xirrReason()).isEqualTo(NoReturnReason.TRADE_AFTER_COMMON_DATE);
    }

    @Test
    void aSoldOutFundDoesNotHoldTheSharedDateBack() {
        int sold = 103;
        NavPoint common = point("2023-01-01", "110");
        twoFunds(List.of(common, point("2023-01-08", "130")), List.of(common));
        priced(sold, List.of(point("2022-06-01", "120")));
        when(store.transactions()).thenReturn(List.of(
                entered(FUND, TransactionKind.BUY, "2022-01-01", "10000"),
                entered(OTHER, TransactionKind.BUY, "2022-01-01", "10000"),
                entered(sold, TransactionKind.BUY, "2022-01-01", "10000"),
                entered(sold, TransactionKind.SELL, "2023-01-01", "11000")));

        var total = new Valuation(store, navs, today, properties).summary().total();

        assertThat(total.xirrPercent()).isEqualByComparingTo("10.00");
    }

    @Test
    void namesTheCountedSipPaymentsThatNobodyHasAnswered() {
        when(properties.allotmentMaxDays()).thenReturn(10);
        when(navs.latest(FUND)).thenReturn(Optional.empty());
        Transaction first = sipRow(TransactionStatus.ALLOTTED, null);
        Transaction second = sipRow(TransactionStatus.ALLOTTED, null);
        when(store.transactions()).thenReturn(List.of(first, second,
                sipRow(TransactionStatus.ALLOTTED, PaymentStatus.CONFIRMED),
                sipRow(TransactionStatus.SKIPPED, PaymentStatus.FAILED),
                sipRow(TransactionStatus.SKIPPED, null),
                sipRow(TransactionStatus.PENDING, null),
                entered(FUND, TransactionKind.BUY, "2022-01-01", "10000")));

        var unconfirmed = new Valuation(store, navs, today, properties).summary().unconfirmed();

        assertThat(unconfirmed.count()).isEqualTo(2);
        assertThat(unconfirmed.amount()).isEqualByComparingTo("10000");
        assertThat(unconfirmed.ids()).containsExactly(first.id(), second.id());
    }

    @Test
    void writesTheUnconfirmedAmountToTwoPlacesLikeOtherMoney() {
        when(properties.allotmentMaxDays()).thenReturn(10);
        when(navs.latest(FUND)).thenReturn(Optional.empty());
        when(store.transactions()).thenReturn(List.of(sipRow(TransactionStatus.ALLOTTED, null)),
                List.of(sipRow(TransactionStatus.ALLOTTED, PaymentStatus.CONFIRMED)));
        Valuation valuation = new Valuation(store, navs, today, properties);

        assertThat(valuation.summary().unconfirmed().amount().toPlainString()).isEqualTo("5000.00");
        assertThat(valuation.summary().unconfirmed().amount().toPlainString()).isEqualTo("0.00");
    }

    private static Transaction sipRow(TransactionStatus status, PaymentStatus payment) {
        return new Transaction(UUID.randomUUID(), UUID.randomUUID(), date("2026-11-24"), FUND, TransactionKind.BUY,
                date("2026-11-24"), new BigDecimal("5000"), status,
                status == TransactionStatus.ALLOTTED ? new BigDecimal("50") : null,
                status == TransactionStatus.ALLOTTED ? UnitsSource.ENTERED : null, null, null, payment);
    }

    /** {@value #FUND} and {@value #OTHER}, each 100 units bought for 10,000 on 2022-01-01. */
    private void twoFunds(List<NavPoint> prices, List<NavPoint> otherPrices) {
        when(properties.allotmentMaxDays()).thenReturn(10);
        when(store.transactions()).thenReturn(List.of(
                entered(FUND, TransactionKind.BUY, "2022-01-01", "10000"),
                entered(OTHER, TransactionKind.BUY, "2022-01-01", "10000")));
        priced(FUND, prices);
        priced(OTHER, otherPrices);
    }

    private void priced(int fund, List<NavPoint> prices) {
        when(navs.latest(fund)).thenReturn(Optional.of(prices.getLast()));
        when(navs.series(eq(fund), any(), any())).thenAnswer(call -> {
            LocalDate from = call.getArgument(1);
            LocalDate to = call.getArgument(2);
            return prices.stream()
                    .filter(price -> !price.date().isBefore(from) && !price.date().isAfter(to))
                    .toList();
        });
    }

    private static Transaction entered(int fund, TransactionKind kind, String date, String amount) {
        return new Transaction(UUID.randomUUID(), null, null, fund, kind, date(date), new BigDecimal(amount),
                TransactionStatus.ALLOTTED, new BigDecimal("100"), UnitsSource.ENTERED, null, null, null);
    }

    private static Transaction bought(String due, String navDate) {
        return new Transaction(UUID.randomUUID(), UUID.randomUUID(), date(due), FUND, TransactionKind.BUY,
                date(due), new BigDecimal("5000"), TransactionStatus.ALLOTTED, new BigDecimal("50"),
                UnitsSource.NAV, new BigDecimal("100"), date(navDate), null);
    }

    private static NavPoint point(String date, String nav) {
        return new NavPoint(date(date), new BigDecimal(nav));
    }

    private static LocalDate date(String date) {
        return LocalDate.parse(date);
    }
}
