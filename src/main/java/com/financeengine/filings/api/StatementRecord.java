package com.financeengine.filings.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One stored revision of a statement.
 *
 * @param unitScale rupees in one unit of a money figure
 * @param holdReasons why it was held; kept after the owner's decision
 * @param decisionNote the owner's; null if the owner has not accepted or rejected it with one
 */
public record StatementRecord(UUID id, UUID companyId, LocalDate periodEnd, int months, Basis basis, int revision,
        Boolean audited, String currency, BigDecimal unitScale, UUID documentId, StatementOrigin origin,
        LocalDate publishedOn, Instant recordedAt, StatementStatus status, List<String> holdReasons,
        String decisionNote, List<FigureRecord> figures) {
}
