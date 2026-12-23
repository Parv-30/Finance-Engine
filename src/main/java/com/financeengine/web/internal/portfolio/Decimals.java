package com.financeengine.web.internal.portfolio;

import java.math.BigDecimal;

/** Decimals leave as strings without exponents, so that the site shows them as they are. */
final class Decimals {

    static String text(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    private Decimals() {
    }
}
