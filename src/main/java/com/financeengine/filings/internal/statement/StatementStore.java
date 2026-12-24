package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StatementStore {

    /** Held until the transaction ends, so that two imports cannot take the same revision. */
    void lock(UUID companyId);

    /** Every revision of the company, oldest recorded first. */
    List<StatementRecord> statements(UUID companyId);

    List<StatementRecord> held(int limit);

    Optional<StatementRecord> statement(UUID id);

    /** @param readId of the PDF read that made it, null for another origin */
    void insert(StatementRecord statement, UUID readId);

    /**
     * Whether the statement was made by a read of this reader version, and by one that found its
     * pages if {@code pagesFound}.
     */
    boolean readBy(UUID statementId, String readerVersion, boolean pagesFound);

    /** Keeps what a read gave. Its document must be stored. */
    void saveReading(PdfReading reading);

    /** Every reading of the company's documents, oldest first. */
    List<ReadEvidence> readings(UUID companyId);

    /** The read that made the statement, empty for another origin. */
    Optional<UUID> readOf(UUID statementId);

    /** False if the statement is not held. */
    boolean acceptByChecks(UUID id, String evidence);

    /** Whether it stands accepted by the checks. */
    boolean acceptedByChecks(UUID id);

    /**
     * False if the statement is not held. One accepted by checks can also be rejected.
     */
    boolean decide(UUID id, StatementStatus status, String note);

    Optional<SourceDocument> document(UUID id);

    /** A stored document of the company with this content. */
    Optional<SourceDocument> document(UUID companyId, String sha256);
}
