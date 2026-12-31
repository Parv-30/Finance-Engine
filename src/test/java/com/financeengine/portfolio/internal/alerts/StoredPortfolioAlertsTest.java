package com.financeengine.portfolio.internal.alerts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.portfolio.api.FundFall;
import com.financeengine.portfolio.api.StuckPurchase;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.internal.config.PortfolioProperties;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Made-up funds and prices; today is 2026-12-31 in India. */
class StoredPortfolioAlertsTest {

    private static final int FUND = 101;
    private static final BigDecimal TEN = new BigDecimal("10");

    private final PortfolioStore store = mock(PortfolioStore.class);
    private final NavHistory navs = mock(NavHistory.class);
    private final PortfolioProperties properties = mock(PortfolioProperties.class);

    // 2026-12-30 20:00 UTC is already the 31st in India.
    private final StoredPortfolioAlerts alerts = new StoredPortfolioAlerts(store, navs,
            Clock.fixed(Instant.parse("2026-12-30T20:00:00Z"), ZoneOffset.UTC), properties);

    @BeforeEach
    void setUp() {
        when(properties.zone()).thenReturn(ZoneId.of("Asia/Kolkata"));
        when(navs.scheme(FUND)).thenReturn(Optional.of(new Scheme(FUND, "Made-up Fund", null, null, null)));
    }

    private void holds(Transaction... rows) {
        when(store.transactions()).thenReturn(List.of(rows));
    }

    private void prices(NavPoint... points) {
        when(navs.series(FUND, date("2026-10-02"), date("2026-12-31"))).thenReturn(List.of(points));
    }

    @Test
    void aFallIsMeasuredFromTheHighestPriceOfTheDays() {
        holds(row(TransactionKind.BUY, TransactionStatus.ALLOTTED, "50"));
        prices(point("2026-10-02", "80"), point("2026-11-10", "125.00"), point("2026-12-30", "110.00"));

        // (125 - 110) / 125 = 0.12
        assertThat(alerts.falls(TEN, 90)).containsExactly(new FundFall(FUND, "Made-up Fund",
                new BigDecimal("125.00"), date("2026-11-10"), new BigDecimal("110.00"), date("2026-12-30"),
                new BigDecimal("12.00")));
    }

    @Test
    void exactlyThePercentCountsAndAShadeLessDoesNot() {
        holds(row(TransactionKind.BUY, TransactionStatus.ALLOTTED, "50"));
        prices(point("2026-11-10", "200"), point("2026-12-30", "180"));
        assertThat(alerts.falls(TEN, 90)).singleElement()
                .satisfies(fall -> assertThat(fall.percent()).isEqualByComparingTo("10"));

        // 9.995 percent, which would round up to 10.00
        prices(point("2026-11-10", "200"), point("2026-12-30", "180.01"));
        assertThat(alerts.falls(TEN, 90)).isEmpty();
    }

    @Test
    void theFallClearsWhenThePriceRecovers() {
        holds(row(TransactionKind.BUY, TransactionStatus.ALLOTTED, "50"));
        prices(point("2026-11-10", "100"), point("2026-12-30", "95"));

        assertThat(alerts.falls(TEN, 90)).isEmpty();
    }

    @Test
    void onlyHeldFundsAreLookedAt() {
        holds(row(TransactionKind.BUY, TransactionStatus.ALLOTTED, "50"),
                row(TransactionKind.SELL, TransactionStatus.ALLOTTED, "50.000"),
                row(TransactionKind.BUY, TransactionStatus.PENDING, null),
                row(TransactionKind.BUY, TransactionStatus.SKIPPED, null));
        prices(point("2026-11-10", "100"), point("2026-12-30", "50"));

        assertThat(alerts.falls(TEN, 90)).isEmpty();
    }

    @Test
    void aHeldFundWithNoPriceInTheDaysIsLeftOut() {
        holds(row(TransactionKind.BUY, TransactionStatus.ALLOTTED, "50"));
        when(navs.series(anyInt(), any(), any())).thenReturn(List.of());

        assertThat(alerts.falls(TEN, 90)).isEmpty();
    }

    @Test
    void aSipPurchasePendingForMoreThanTheDaysIsStuck() {
        UUID sip = UUID.randomUUID();
        Transaction old = sipRow(sip, "2026-12-20", TransactionStatus.PENDING);
        holds(old,
                sipRow(sip, "2026-12-21", TransactionStatus.PENDING),
                sipRow(sip, "2026-11-01", TransactionStatus.ALLOTTED),
                sipRow(sip, "2026-11-02", TransactionStatus.SKIPPED),
                row(TransactionKind.BUY, TransactionStatus.PENDING, null));

        assertThat(alerts.stuck(10)).singleElement().satisfies(stuck -> {
            assertThat(stuck.transactionId()).isEqualTo(old.id());
            assertThat(stuck.fundName()).isEqualTo("Made-up Fund");
            assertThat(stuck.tradeDate()).isEqualTo(date("2026-12-20"));
            assertThat(stuck.amount()).isEqualByComparingTo("5000");
        });
    }

    @Test
    void aPurchaseWaitingBecausePastPricesWereNotLoadedSaysSo() {
        holds(sipRow(UUID.randomUUID(), "2026-12-01", TransactionStatus.PENDING));
        when(navs.historyComplete(FUND, date("2026-12-01"))).thenReturn(false);

        assertThat(alerts.stuck(10)).singleElement()
                .satisfies(stuck -> assertThat(stuck.why()).isEqualTo(StuckPurchase.Why.HISTORY_NOT_LOADED));
    }

    @Test
    void aPurchaseWithLoadedHistoryIsUnexplainedOnlyIfItsPriceIsCertain() {
        holds(sipRow(UUID.randomUUID(), "2026-12-01", TransactionStatus.PENDING));
        when(properties.allotmentMaxDays()).thenReturn(7);
        when(navs.historyComplete(FUND, date("2026-12-01"))).thenReturn(true);

        assertThat(alerts.stuck(10)).singleElement()
                .satisfies(stuck -> assertThat(stuck.why()).isEqualTo(StuckPurchase.Why.PRICE_NOT_CERTAIN));

        when(navs.allotmentNav(FUND, date("2026-12-01"), 7)).thenReturn(Optional.of(point("2026-12-01", "10")));
        assertThat(alerts.stuck(10)).singleElement()
                .satisfies(stuck -> assertThat(stuck.why()).isEqualTo(StuckPurchase.Why.UNEXPLAINED));
    }

    private static Transaction row(TransactionKind kind, TransactionStatus status, String units) {
        return new Transaction(UUID.randomUUID(), null, null, FUND, kind, date("2026-01-05"),
                new BigDecimal("5000"), status, units == null ? null : new BigDecimal(units), null, null, null,
                null);
    }

    private static Transaction sipRow(UUID sip, String tradeDate, TransactionStatus status) {
        return new Transaction(UUID.randomUUID(), sip, date(tradeDate), FUND, TransactionKind.BUY,
                date(tradeDate), new BigDecimal("5000"), status, null, null, null, null, null);
    }

    private static NavPoint point(String date, String nav) {
        return new NavPoint(date(date), new BigDecimal(nav));
    }

    private static LocalDate date(String text) {
        return LocalDate.parse(text);
    }
}
