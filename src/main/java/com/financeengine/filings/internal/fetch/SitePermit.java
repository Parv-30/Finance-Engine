package com.financeengine.filings.internal.fetch;

import java.net.URI;
import java.time.LocalDate;
import java.util.Set;

/**
 * What the owner has approved for one site.
 *
 * @param documentHosts other hosts its documents may come from
 * @param verdict what the terms allow; null while they are unread
 * @param riskAcceptedOn when the owner accepted terms that are unclear; else null
 */
public record SitePermit(URI listingUrl, Set<String> documentHosts, Verdict verdict, LocalDate riskAcceptedOn,
        State state) {

    public enum Verdict { ALLOWED, UNCLEAR, FORBIDDEN }

    public enum State { ACTIVE, BLOCKED }

    public SitePermit {
        documentHosts = documentHosts == null ? Set.of() : Set.copyOf(documentHosts);
    }
}
