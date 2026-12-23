package com.financeengine.filings.internal.statement;

import java.math.BigDecimal;
import java.util.Map;

/**
 * The figures of one statement as reported. An item that is absent is unknown.
 *
 * @param unitScale rupees in one unit of a money item
 */
public record Amounts(BigDecimal unitScale, Map<Item, BigDecimal> values) {

    public Amounts {
        values = Map.copyOf(values);
    }
}
