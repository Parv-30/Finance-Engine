package com.financeengine.filings.api;

import java.time.LocalDate;
import java.util.List;

/**
 * An entry as the owner gives it.
 *
 * @param reactivate true to make a blocked entry active again
 */
public record SiteDraft(String listingUrl, List<String> documentHosts, String termsUrl, LocalDate termsReadOn,
        String termsNote, SiteVerdict verdict, LocalDate riskAcceptedOn, boolean reactivate) {
}
