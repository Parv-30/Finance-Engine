package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * An allotted transaction. Amount and units are positive; the kind gives the direction.
 *
 * @param navDate the date of the NAV the units were worked out from; null if they were entered
 */
public record Trade(Kind kind, LocalDate date, BigDecimal amount, BigDecimal units, LocalDate navDate) {

    public enum Kind {
        BUY, SELL
    }

    public Trade(Kind kind, LocalDate date, BigDecimal amount, BigDecimal units) {
        this(kind, date, amount, units, null);
    }

    /** XIRR only: money buys units on the allotment date. Holdings and the graph keep {@code date}. */
    LocalDate cashFlowDate() {
        return kind == Kind.BUY && navDate != null ? navDate : date;
    }
}
