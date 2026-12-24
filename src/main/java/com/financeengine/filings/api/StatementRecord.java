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
 * @param acceptedBy who accepted it, also after a later rejection; null if it was accepted on import
 *         or never accepted
 * @param evidence what the checks accepted it on; empty unless accepted by checks
 */
public record StatementRecord(UUID id, UUID companyId, LocalDate periodEnd, int months, Basis basis, int revision,
        Boolean audited, String currency, BigDecimal unitScale, UUID documentId, StatementOrigin origin,
        LocalDate publishedOn, Instant recordedAt, StatementStatus status, List<String> holdReasons,
        String decisionNote, List<FigureRecord> figures, AcceptedBy acceptedBy, List<String> evidence) {

    /** A statement nobody has accepted by a decision. */
    public StatementRecord(UUID id, UUID companyId, LocalDate periodEnd, int months, Basis basis, int revision,
            Boolean audited, String currency, BigDecimal unitScale, UUID documentId, StatementOrigin origin,
            LocalDate publishedOn, Instant recordedAt, StatementStatus status, List<String> holdReasons,
            String decisionNote, List<FigureRecord> figures) {
        this(id, companyId, periodEnd, months, basis, revision, audited, currency, unitScale, documentId, origin,
                publishedOn, recordedAt, status, holdReasons, decisionNote, figures, null, List.of());
    }
}
