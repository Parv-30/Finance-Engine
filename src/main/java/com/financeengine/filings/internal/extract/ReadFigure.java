package com.financeengine.filings.internal.extract;

import java.math.BigDecimal;
import java.util.List;

/**
 * One item as reported.
 *
 * @param previous the year before, null if unknown
 * @param unitScale rupees in one unit of the value; 1 for per share figures and counts
 */
public record ReadFigure(BigDecimal value, BigDecimal previous, BigDecimal unitScale,
        List<SourceLine> sources) {
}
