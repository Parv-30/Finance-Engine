package com.financeengine.filings.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * @param pages given or found; null while they are still to be found
 * @param readerVersion null until the pages have been read
 * @param statementId of the statement this read made, or null
 */
public record ReadRecord(UUID id, UUID documentId, LocalDate periodEnd, Basis basis, ReadPages pages,
        ReadStatus status, List<String> problems, String readerVersion, UUID runId, Instant createdAt,
        UUID statementId) {
}
