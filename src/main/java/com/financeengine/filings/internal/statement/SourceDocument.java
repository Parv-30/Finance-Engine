package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.DocumentKind;
import java.time.LocalDate;
import java.util.UUID;

/** What a statement needs to know of its document. */
public record SourceDocument(UUID id, UUID companyId, LocalDate publishedOn, String sha256, DocumentKind kind) {
}
