package com.financeengine.filings.internal.site;

import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteState;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** The site table without a database. */
class MemorySiteStore implements SiteStore {

    private final Map<UUID, Site> rows = new HashMap<>();

    @Override
    public Optional<Site> site(UUID companyId) {
        return Optional.ofNullable(rows.get(companyId));
    }

    @Override
    public Optional<Site> forUpdate(UUID companyId) {
        return site(companyId);
    }

    @Override
    public void save(Site site) {
        rows.put(site.companyId(), site);
    }

    @Override
    public void block(UUID companyId, String reason) {
        Site site = rows.get(companyId);
        rows.put(companyId, new Site(companyId, site.listingUrl(), site.documentHosts(), site.termsUrl(),
                site.termsReadOn(), site.termsNote(), site.verdict(), site.riskAcceptedOn(), SiteState.BLOCKED,
                reason));
    }
}
