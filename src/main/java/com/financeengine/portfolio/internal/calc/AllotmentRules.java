package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/** Works out the units a purchase buys. */
public record AllotmentRules(BigDecimal stampDutyPercent, LocalDate stampDutyFrom, int unitDecimals) {

    public BigDecimal stampDuty(BigDecimal amount, LocalDate tradeDate) {
        if (tradeDate.isBefore(stampDutyFrom)) {
            return Money.rounded(BigDecimal.ZERO);
        }
        return Money.rounded(amount.multiply(stampDutyPercent).movePointLeft(2));
    }

    public BigDecimal units(BigDecimal amount, LocalDate tradeDate, BigDecimal nav) {
        BigDecimal invested = amount.subtract(stampDuty(amount, tradeDate));
        return invested.divide(nav, unitDecimals, RoundingMode.HALF_UP);
    }
}
