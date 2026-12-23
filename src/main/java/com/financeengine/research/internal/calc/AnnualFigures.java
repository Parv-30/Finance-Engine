package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * One accepted annual statement. An absent item is unknown, never zero. {@code publishedOn} is the
 * day the report came out, empty if not known; the day it was loaded is not a substitute.
 */
public record AnnualFigures(LocalDate periodEnd, Optional<LocalDate> publishedOn,
        Map<FigureItem, BigDecimal> values) {

    public AnnualFigures {
        values = Map.copyOf(values);
    }
}
