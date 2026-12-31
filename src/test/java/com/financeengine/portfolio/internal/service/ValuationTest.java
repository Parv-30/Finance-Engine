package com.financeengine.portfolio.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.portfolio.api.HistoryPoint;
import com.financeengine.portfolio.api.NoReturnReason;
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
