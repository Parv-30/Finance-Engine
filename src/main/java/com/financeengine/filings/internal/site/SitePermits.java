package com.financeengine.filings.internal.site;

import com.financeengine.filings.api.Site;
import com.financeengine.filings.internal.document.WebAddress;
import com.financeengine.filings.internal.fetch.SitePermit;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;

/** An entry as the fetcher takes it. */
final class SitePermits {

    private SitePermits() {
    }

    static SitePermit of(Site site) {
        SitePermit.Verdict verdict = site.verdict() == null ? null
                : SitePermit.Verdict.valueOf(site.verdict().name());
        return new SitePermit(URI.create(site.listingUrl()), Set.copyOf(site.documentHosts()), verdict,
                site.riskAcceptedOn(), SitePermit.State.valueOf(site.state().name()));
    }

    /** The listing host and the document hosts. */
    static Set<String> hosts(Site site) {
        Set<String> hosts = new HashSet<>(site.documentHosts());
        hosts.add(WebAddress.host(URI.create(site.listingUrl()).getHost()));
        return hosts;
    }
}
