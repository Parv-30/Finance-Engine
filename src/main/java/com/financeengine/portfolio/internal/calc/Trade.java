package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;

/** An allotted transaction. Amount and units are positive; the kind gives the direction. */
public record Trade(Kind kind, LocalDate date, BigDecimal amount, BigDecimal units) {

    public enum Kind {
        BUY, SELL
    }
}
