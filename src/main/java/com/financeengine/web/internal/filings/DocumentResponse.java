package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentSource;
import com.financeengine.filings.api.DocumentStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** A document as version 1 sends it. */
record DocumentResponse(UUID id, UUID companyId, String sha256, DocumentSource source, String url,
        String originalName, DocumentKind kind, DocumentStatus status, LocalDate publishedOn, Instant firstSeenAt,
        Instant storedAt, String problem) {

    static DocumentResponse of(DocumentRecord document) {
        return new DocumentResponse(document.id(), document.companyId(), document.sha256(), document.source(),
                document.url(), document.originalName(), document.kind(), document.status(), document.publishedOn(),
                document.firstSeenAt(), document.storedAt(), document.problem());
    }
}
