package com.financeengine.filings.internal.accuracy;

import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.ReadEvidence;
import com.financeengine.filings.internal.statement.SourceDocument;
import com.financeengine.filings.internal.statement.StatementStore;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** What a dry run may see of one company. Nothing can be written through it. */
class WithheldStore implements StatementStore {

    private final StatementStore store;
    private final List<StatementRecord> statements;
    private final List<ReadEvidence> readings;

    WithheldStore(StatementStore store, List<StatementRecord> statements, List<ReadEvidence> readings) {
        this.store = store;
        this.statements = statements;
        this.readings = readings;
    }

    @Override
    public List<StatementRecord> statements(UUID companyId) {
        return statements;
    }

    @Override
    public List<ReadEvidence> readings(UUID companyId) {
        return readings;
    }

    @Override
    public Optional<UUID> readOf(UUID statementId) {
        return store.readOf(statementId);
    }

    @Override
    public Optional<SourceDocument> document(UUID id) {
        return store.document(id);
    }

    @Override
    public Optional<SourceDocument> document(UUID companyId, String sha256) {
        return store.document(companyId, sha256);
    }

    @Override
    public void lock(UUID companyId) {
        throw refused();
    }

    @Override
    public List<StatementRecord> held(int limit) {
        throw refused();
    }

    @Override
    public Optional<StatementRecord> statement(UUID id) {
        throw refused();
    }

    @Override
    public void insert(StatementRecord statement, UUID readId) {
        throw refused();
    }

    @Override
    public boolean readBy(UUID statementId, String readerVersion, boolean pagesFound) {
        throw refused();
    }

    @Override
    public void saveReading(PdfReading reading) {
        throw refused();
    }

    @Override
    public boolean acceptByChecks(UUID id, String evidence) {
        throw refused();
    }

    @Override
    public boolean acceptedByChecks(UUID id) {
        throw refused();
    }

    @Override
    public boolean decide(UUID id, StatementStatus status, String note) {
        throw refused();
    }

    private static UnsupportedOperationException refused() {
        return new UnsupportedOperationException("A dry run only reads");
    }
}
