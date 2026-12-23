package com.financeengine.filings.internal.statement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * One statement of a sheet.
 *
 * @param audited null if the sheet says unknown
 * @param publishedOn null if the sheet gives no date
 */
public record SheetStatement(String isin, LocalDate periodEnd, Basis basis, Boolean audited,
        BigDecimal unitScale, String documentSha256, LocalDate publishedOn, Map<Item, SheetFigure> figures) {

    public SheetStatement {
        figures = Map.copyOf(figures);
    }

    public Amounts amounts() {
        return new Amounts(unitScale, figures.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, figure -> figure.getValue().value())));
    }
}
