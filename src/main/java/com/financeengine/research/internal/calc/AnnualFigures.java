package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/** One accepted annual statement. An absent item is unknown, never zero. */
public record AnnualFigures(LocalDate periodEnd, Map<FigureItem, BigDecimal> values) {

    public AnnualFigures {
        values = Map.copyOf(values);
    }
}
