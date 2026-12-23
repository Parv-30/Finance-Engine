package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.statement.Amounts;
import com.financeengine.filings.internal.statement.Item;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the reader made of the pages. Nothing here is accepted: that is for the checks and the
 * evidence.
 *
 * @param unitScale rupees in one unit of a money item, null if nothing was read
 * @param figures of the first reading, by position
 * @param agreed items the second reading gives the same, both years
 * @param summed items whose every line is inside a balance sheet section sum that holds
 * @param unmatched lines with figures that no label matched
 */
public record Reading(String readerVersion, BigDecimal unitScale, Map<Item, ReadFigure> figures,
        Set<Item> agreed, Set<Item> summed, List<Problem> problems, List<SourceLine> unmatched) {

    /** The year asked for, for the statement checks. Only call it when something was read. */
    public Amounts amounts() {
        return new Amounts(unitScale, figures.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, figure -> figure.getValue().value())));
    }
}
