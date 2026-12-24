package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A site entry as version 1 sends it. */
record SiteResponse(UUID companyId, String listingUrl, List<String> documentHosts, String termsUrl,
        LocalDate termsReadOn, String termsNote, SiteVerdict verdict, LocalDate riskAcceptedOn, SiteState state,
        String blockedReason) {

    static SiteResponse of(Site site) {
        return new SiteResponse(site.companyId(), site.listingUrl(), site.documentHosts(), site.termsUrl(),
                site.termsReadOn(), site.termsNote(), site.verdict(), site.riskAcceptedOn(), site.state(),
                site.blockedReason());
    }
}
