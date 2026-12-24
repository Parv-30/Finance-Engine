package com.financeengine.filings.internal.document;

import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The document rows. Adding or marking the same thing twice changes nothing. */
public interface DocumentStore {

    /** Oldest first. */
    List<DocumentRecord> documents(UUID companyId, int limit);

    Optional<DocumentRecord> document(UUID id);

    /** False if the company already has this address. */
    boolean addListed(UUID companyId, String url, String name, Instant at);

    /** False if the company already has this content. */
    boolean addFromInbox(UUID companyId, String sha256, String name, Instant at);

    boolean holds(UUID companyId, String sha256);

    /** The listed documents, those never tried first, then the longest untried. */
    List<DocumentRecord> pending(UUID companyId);

    void markStored(UUID id, String sha256, Instant at);

    void markTried(UUID id, Instant at, String problem);

    /** The address of a stored document stays as it is. */
    void update(UUID id, DocumentKind kind, LocalDate publishedOn, String url);
}
