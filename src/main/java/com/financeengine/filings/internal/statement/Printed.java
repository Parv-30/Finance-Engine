package com.financeengine.filings.internal.statement;

import java.math.BigDecimal;

/** Comparing a printed figure with another of the same item. */
public final class Printed {

    private Printed() {
    }

    /** More than half of the last printed place apart, in rupees for a money item. */
    public static boolean differs(Item item, BigDecimal printed, BigDecimal unitScale, BigDecimal other,
            BigDecimal otherScale) {
        BigDecimal scale = item.kind() == Item.Kind.MONEY ? unitScale : BigDecimal.ONE;
        BigDecimal ofOther = item.kind() == Item.Kind.MONEY ? otherScale : BigDecimal.ONE;
        BigDecimal half = printed.ulp().multiply(scale).divide(BigDecimal.valueOf(2));
        return other.multiply(ofOther).subtract(printed.multiply(scale)).abs().compareTo(half) > 0;
    }
}
