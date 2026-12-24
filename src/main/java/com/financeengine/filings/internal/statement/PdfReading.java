package com.financeengine.filings.internal.statement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param unitScale rupees in one unit of a money figure
 * @param reasons what the reader could not read or does not trust
 * @param pagesFound the pages were found by their headings, not given by the owner
 * @param pages the marks of the pages read, to tell a copy of them
 */
public record PdfReading(UUID readId, UUID documentId, LocalDate periodEnd, Basis basis, String readerVersion,
        BigDecimal unitScale, List<Figure> figures, List<String> reasons,
        boolean pagesFound, List<PageMarks> pages) {

    /**
     * @param previous the year before, null if unknown
     * @param agreed both readings gave the same, for both years
     * @param summed inside a balance sheet section sum that holds
     */
    public record Figure(Item item, BigDecimal value, BigDecimal previous, int page, boolean agreed,
            boolean summed) {
    }
}
