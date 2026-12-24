package com.financeengine.filings.internal.document;

import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentSource;
import com.financeengine.filings.api.DocumentStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** The document table without a database, with its unique keys. */
public class MemoryDocumentStore implements DocumentStore {

    private final Map<UUID, DocumentRecord> rows = new LinkedHashMap<>();
    private final Map<UUID, Instant> tried = new HashMap<>();

    public List<DocumentRecord> all() {
        return new ArrayList<>(rows.values());
    }

    @Override
    public List<DocumentRecord> documents(UUID companyId, int limit) {
        return rows.values().stream().filter(row -> row.companyId().equals(companyId)).limit(limit).toList();
    }

    @Override
    public Optional<DocumentRecord> document(UUID id) {
        return Optional.ofNullable(rows.get(id));
    }

    @Override
    public boolean addListed(UUID companyId, String url, String name, Instant at) {
        if (rows.values().stream().anyMatch(row -> row.companyId().equals(companyId) && url.equals(row.url()))) {
            return false;
        }
        put(new DocumentRecord(UUID.randomUUID(), companyId, null, DocumentSource.SITE, url, name,
                DocumentKind.UNKNOWN, DocumentStatus.LISTED, null, at, null, null));
        return true;
    }

    @Override
    public boolean addFromInbox(UUID companyId, String sha256, String name, Instant at) {
        if (holds(companyId, sha256)) {
            return false;
        }
        put(new DocumentRecord(UUID.randomUUID(), companyId, sha256, DocumentSource.INBOX, null, name,
                DocumentKind.UNKNOWN, DocumentStatus.STORED, null, at, at, null));
        return true;
    }

    @Override
    public boolean holds(UUID companyId, String sha256) {
        return rows.values().stream()
                .anyMatch(row -> row.companyId().equals(companyId) && Objects.equals(row.sha256(), sha256));
    }

    @Override
    public List<DocumentRecord> pending(UUID companyId) {
        return rows.values().stream()
                .filter(row -> row.companyId().equals(companyId) && row.status() == DocumentStatus.LISTED)
                .sorted(Comparator.comparing((DocumentRecord row) -> tried.get(row.id()),
                        Comparator.nullsFirst(Comparator.naturalOrder())))
                .toList();
    }

    @Override
    public void markStored(UUID id, String sha256, Instant at) {
        DocumentRecord row = rows.get(id);
        if (row.status() == DocumentStatus.LISTED) {
            put(new DocumentRecord(id, row.companyId(), sha256, row.source(), row.url(), row.originalName(),
                    row.kind(), DocumentStatus.STORED, row.publishedOn(), row.firstSeenAt(), at, null));
        }
    }

    @Override
    public void markTried(UUID id, Instant at, String problem) {
        DocumentRecord row = rows.get(id);
        tried.put(id, at);
        put(new DocumentRecord(id, row.companyId(), row.sha256(), row.source(), row.url(), row.originalName(),
                row.kind(), row.status(), row.publishedOn(), row.firstSeenAt(), row.storedAt(), problem));
    }

    @Override
    public void update(UUID id, DocumentKind kind, LocalDate publishedOn, String url) {
        DocumentRecord row = rows.get(id);
        if (url != null && rows.values().stream().anyMatch(other -> !other.id().equals(id)
                && other.companyId().equals(row.companyId()) && url.equals(other.url()))) {
            throw new DocumentConflictException("Another document has this address");
        }
        put(new DocumentRecord(id, row.companyId(), row.sha256(), row.source(), url, row.originalName(), kind,
                row.status(), publishedOn, row.firstSeenAt(), row.storedAt(), row.problem()));
    }

    private void put(DocumentRecord row) {
        rows.put(row.id(), row);
    }
}
