package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** How rupee amounts are rounded. */
final class Money {

    private Money() {
    }

    static BigDecimal rounded(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }
}
