package com.financeengine.filings.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What other modules read of the statements. */
public interface Financials {

    /** Latest accepted revision of each annual period known on asOf, oldest first. */
    List<Statement> annual(UUID companyId, Basis basis, LocalDate asOf);

    boolean hasHeld(UUID companyId);
}
