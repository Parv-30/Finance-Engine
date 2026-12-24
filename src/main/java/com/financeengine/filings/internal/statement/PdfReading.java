package com.financeengine.filings.internal.statement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param unitScale rupees in one unit of a money figure
 * @param reasons what the reader could not read or does not trust
 */
public record PdfReading(UUID readId, UUID documentId, LocalDate periodEnd, Basis basis, String readerVersion,
        BigDecimal unitScale, List<Figure> figures, List<String> reasons) {

    /** @param previous the year before, null if unknown */
    public record Figure(Item item, BigDecimal value, BigDecimal previous, int page) {
    }
}
