package com.financeengine.filings.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A company's entry in the site register. All but the company, address, hosts and state may be null. */
public record Site(UUID companyId, String listingUrl, List<String> documentHosts, String termsUrl,
        LocalDate termsReadOn, String termsNote, SiteVerdict verdict, LocalDate riskAcceptedOn, SiteState state,
        String blockedReason) {
}
