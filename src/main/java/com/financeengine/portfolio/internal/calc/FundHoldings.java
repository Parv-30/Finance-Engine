package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * One fund's allotted trades and the latest NAV to value them with.
 *
 * @param prices the NAVs by date that a date shared with other funds is looked for in
 */
public record FundHoldings(List<Trade> trades, BigDecimal latestNav, LocalDate navDate,
        NavigableMap<LocalDate, BigDecimal> prices) {

    public FundHoldings(List<Trade> trades, BigDecimal latestNav, LocalDate navDate) {
        this(trades, latestNav, navDate, new TreeMap<>(Map.of(navDate, latestNav)));
    }

    public BigDecimal unitsHeld() {
        return trades.stream()
                .map(trade -> trade.kind() == Trade.Kind.BUY ? trade.units() : trade.units().negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Never before the latest trade, whose units the value already counts. */
    LocalDate valueDate() {
        return trades.stream()
                .map(Trade::date)
                .reduce(navDate, (latest, date) -> date.isAfter(latest) ? date : latest);
    }

    BigDecimal value() {
        return valueAt(latestNav);
    }

    BigDecimal valueAt(BigDecimal nav) {
        return Money.rounded(unitsHeld().multiply(nav));
    }

    /** The newest price on or before the date and at most {@code maxDays} older, or null. */
    BigDecimal navOn(LocalDate date, int maxDays) {
        var price = prices.floorEntry(date);
        return price == null || price.getKey().isBefore(date.minusDays(maxDays)) ? null : price.getValue();
    }
}
