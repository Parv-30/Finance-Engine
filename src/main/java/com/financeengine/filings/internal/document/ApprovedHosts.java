package com.financeengine.filings.internal.document;

import java.util.Set;
import java.util.UUID;

/** The hosts of a company's site entry; none if it has no entry. */
public interface ApprovedHosts {

    Set<String> of(UUID companyId);
}
