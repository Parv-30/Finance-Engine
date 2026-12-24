package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.StatementRecord;
import java.util.List;
import java.util.UUID;

/**
 * Automatic acceptance of statements read from a PDF (RFC 0006). Called inside the transaction that
 * holds the company's lock.
 */
public interface Acceptance {

    /** Whether the owner has switched it on for this reader version. */
    boolean on(String readerVersion);

    /** The conditions the statement does not meet; empty if it meets all. */
    List<String> unmet(ReportingKind kind, StatementRecord candidate, UUID readId);

    /** Accepts each held statement of the company that now meets every condition. */
    void judge(UUID companyId, ReportingKind kind);
}
