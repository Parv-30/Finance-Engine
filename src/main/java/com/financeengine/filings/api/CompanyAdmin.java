package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/**
 * Changes to the list of companies. There is no way to delete one.
 *
 * <p>A request with a value that is not acceptable throws {@link InvalidCompanyException}, an unknown
 * ID {@link CompanyNotFoundException}, and an ISIN that another company has
 * {@link CompanyConflictException}. A refused request changes nothing.
 */
public interface CompanyAdmin {

    /** By name, at most {@code limit} companies. */
    List<CompanyRecord> companies(int limit);

    CompanyRecord add(CompanyDraft company);

    /** Replaces every detail, the ISINs included. */
    CompanyRecord update(UUID id, CompanyDraft company);
}
