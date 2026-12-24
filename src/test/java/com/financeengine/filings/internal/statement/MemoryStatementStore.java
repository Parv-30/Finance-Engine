package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessResourceFailureException;

public class MemoryStatementStore implements StatementStore {

    public final List<StatementRecord> statements = new ArrayList<>();
    final List<SourceDocument> documents = new ArrayList<>();
    final List<String> hashes = new ArrayList<>();
    final List<UUID> locked = new ArrayList<>();
    LocalDate failingPeriod;
    private final Map<UUID, UUID> readIds = new HashMap<>();
    public final Map<UUID, String> readerVersions = new HashMap<>();

    public final Map<UUID, ReadEvidence> readings = new LinkedHashMap<>();
    public final Map<UUID, String> evidence = new HashMap<>();
    private final Set<UUID> byChecks = new HashSet<>();

    public void addDocument(SourceDocument document, String sha256) {
        documents.add(document);
        hashes.add(sha256);
    }

    @Override
    public void lock(UUID companyId) {
        locked.add(companyId);
    }

    @Override
    public List<StatementRecord> statements(UUID companyId) {
        return statements.stream().filter(one -> one.companyId().equals(companyId)).toList();
    }

    @Override
    public List<StatementRecord> held(int limit) {
        return statements.stream().filter(one -> one.status() == StatementStatus.HELD).limit(limit).toList();
    }

    @Override
    public Optional<StatementRecord> statement(UUID id) {
        return statements.stream().filter(one -> one.id().equals(id)).findFirst();
    }

    @Override
    public void insert(StatementRecord statement, UUID readId) {
        if (statement.periodEnd().equals(failingPeriod)) {
            throw new DataAccessResourceFailureException("made up");
        }
        statements.add(statement);
        readIds.put(statement.id(), readId);
    }

    @Override
    public boolean readBy(UUID statementId, String readerVersion, boolean pagesFound) {
        ReadEvidence read = readings.get(readIds.get(statementId));
        return readerVersion.equals(readerVersions.get(readIds.get(statementId)))
                && (!pagesFound || read != null && read.reading().pagesFound());
    }

    @Override
    public void saveReading(PdfReading reading) {
        SourceDocument document = document(reading.documentId()).orElseThrow();
        readings.put(reading.readId(),
                new ReadEvidence(reading, document.sha256(), document.kind(), reading.reasons().isEmpty()));
    }

    @Override
    public List<ReadEvidence> readings(UUID companyId) {
        return List.copyOf(readings.values());
    }

    @Override
    public Optional<UUID> readOf(UUID statementId) {
        return Optional.ofNullable(readIds.get(statementId));
    }

    @Override
    public boolean acceptByChecks(UUID id, String why) {
        if (!change(id, StatementStatus.ACCEPTED, null, false, AcceptedBy.CHECKS)) {
            return false;
        }
        byChecks.add(id);
        evidence.put(id, why);
        return true;
    }

    @Override
    public boolean acceptedByChecks(UUID id) {
        return byChecks.contains(id) && statement(id).orElseThrow().status() == StatementStatus.ACCEPTED;
    }

    @Override
    public boolean decide(UUID id, StatementStatus status, String note) {
        return change(id, status, note, status == StatementStatus.REJECTED && acceptedByChecks(id), null);
    }

    private boolean change(UUID id, StatementStatus status, String note, boolean alsoAccepted,
            AcceptedBy by) {
        for (int i = 0; i < statements.size(); i++) {
            StatementRecord old = statements.get(i);
            if (old.id().equals(id) && (old.status() == StatementStatus.HELD || alsoAccepted)) {
                statements.set(i, new StatementRecord(old.id(), old.companyId(), old.periodEnd(), old.months(),
                        old.basis(), old.revision(), old.audited(), old.currency(), old.unitScale(),
                        old.documentId(), old.origin(), old.publishedOn(), old.recordedAt(), status,
                        old.holdReasons(), note, old.figures(), by == null ? old.acceptedBy() : by, old.evidence()));
                return true;
            }
        }
        return false;
    }

    @Override
    public Optional<SourceDocument> document(UUID id) {
        return documents.stream().filter(one -> one.id().equals(id)).findFirst();
    }

    @Override
    public Optional<SourceDocument> document(UUID companyId, String sha256) {
        for (int i = 0; i < documents.size(); i++) {
            if (documents.get(i).companyId().equals(companyId) && hashes.get(i).equals(sha256)) {
                return Optional.of(documents.get(i));
            }
        }
        return Optional.empty();
    }
}
