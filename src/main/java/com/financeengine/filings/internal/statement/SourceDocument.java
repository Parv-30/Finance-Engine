package com.financeengine.filings.internal.statement;

import java.time.LocalDate;
import java.util.UUID;

/** What a statement needs to know of its document. */
record SourceDocument(UUID id, UUID companyId, LocalDate publishedOn) {
}
