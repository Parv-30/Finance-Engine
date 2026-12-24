package com.financeengine.filings.internal.site;

import com.financeengine.filings.api.Site;
import java.util.Optional;
import java.util.UUID;

/** The site rows. */
interface SiteStore {

    Optional<Site> site(UUID companyId);

    /** As {@link #site}, with the row locked until the transaction ends. */
    Optional<Site> forUpdate(UUID companyId);

    void save(Site site);

    void block(UUID companyId, String reason);
}
