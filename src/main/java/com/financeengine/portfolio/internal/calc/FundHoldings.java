package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** One fund's allotted trades and the latest NAV to value them with. */
public record FundHoldings(List<Trade> trades, BigDecimal latestNav, LocalDate navDate) {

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
        return Money.rounded(unitsHeld().multiply(latestNav));
    }
}
