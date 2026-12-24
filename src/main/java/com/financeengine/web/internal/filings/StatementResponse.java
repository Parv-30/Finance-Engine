package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A stored revision of a statement as version 1 sends it. Decimals are strings. */
record StatementResponse(UUID id, UUID companyId, LocalDate periodEnd, int months, Basis basis, int revision,
        Boolean audited, String currency, String unitScale, UUID documentId, StatementOrigin origin,
        LocalDate publishedOn, Instant recordedAt, StatementStatus status, List<String> holdReasons,
        String decisionNote, List<Figure> figures, AcceptedBy acceptedBy, List<String> evidence) {

    record Figure(Item item, String value, Integer page, String tag, String context) {

        static Figure of(FigureRecord figure) {
            return new Figure(figure.item(), figure.value().toPlainString(), figure.page(), figure.tag(),
                    figure.context());
        }
    }

    static StatementResponse of(StatementRecord statement) {
        return new StatementResponse(statement.id(), statement.companyId(), statement.periodEnd(),
                statement.months(), statement.basis(), statement.revision(), statement.audited(),
                statement.currency(), statement.unitScale().toPlainString(), statement.documentId(),
                statement.origin(), statement.publishedOn(), statement.recordedAt(), statement.status(),
                statement.holdReasons(), statement.decisionNote(),
                statement.figures().stream().map(Figure::of).toList(), statement.acceptedBy(), statement.evidence());
    }
}
