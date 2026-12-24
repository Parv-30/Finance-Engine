package com.financeengine.filings.api;

import java.util.Optional;
import java.util.UUID;

/**
 * The sites the scraper may be run against. An unknown company throws {@link CompanyNotFoundException}.
 */
public interface SiteRegister {

    Optional<Site> site(UUID companyId);

    /**
     * Replaces the entry. A new listing address or document host clears the verdict and the risk
     * acceptance, whatever is given with it.
     *
     * @throws InvalidSiteException if a value is not acceptable
     */
    Site save(UUID companyId, SiteDraft site);

    /**
     * Starts a run that collects the site's documents.
     *
     * @return the ID of the run
     * @throws SiteNotPermittedException if the entry does not permit fetching
     */
    UUID collect(UUID companyId);
}
