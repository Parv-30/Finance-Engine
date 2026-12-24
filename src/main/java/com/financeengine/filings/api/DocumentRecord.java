package com.financeengine.filings.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param sha256 of the file; null until it is stored
 * @param url where a site document is; null for an inbox document
 * @param publishedOn null unless the owner has set it
 * @param problem why the last attempt to fetch it failed, or null
 */
public record DocumentRecord(UUID id, UUID companyId, String sha256, DocumentSource source, String url,
        String originalName, DocumentKind kind, DocumentStatus status, LocalDate publishedOn, Instant firstSeenAt,
        Instant storedAt, String problem) {
}
