package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/**
 * Loading statements and deciding on held ones. An unknown company throws
 * {@link CompanyNotFoundException}, an unknown document {@link DocumentNotFoundException}, an unknown
 * statement {@link StatementNotFoundException} and a value that is not acceptable
 * {@link InvalidStatementException}.
 */
public interface StatementReview {

    /** Reads every CSV file in the inbox. Each is taken whole or not at all, and left where it is. */
    SheetImportReport importSheets();

    /**
     * @return the revisions this created, accepted or held
     * @throws InvalidStatementException if the file cannot be taken
     */
    List<StatementRecord> readXbrl(UUID documentId);

    /** Every revision, newest period first, at most {@code limit}. */
    List<StatementRecord> statements(UUID companyId, int limit);

    /** Oldest first, at most {@code limit}. */
    List<StatementRecord> held(int limit);

    /** @throws StatementConflictException if the statement is not held */
    StatementRecord accept(UUID id, String note);

    /**
     * Also for a statement the checks accepted.
     *
     * @param note may be null
     * @throws StatementConflictException if the statement is neither held nor accepted by checks
     */
    StatementRecord reject(UUID id, String note);
}
