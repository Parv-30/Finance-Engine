package com.financeengine.web.internal.prices;

import java.math.BigDecimal;

/** Decimals leave as strings without exponents, so that no reader of the JSON rounds them. */
final class Decimals {

    static String text(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    private Decimals() {
    }
}
