package com.financeengine.filings.internal.site;

import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.InvalidSiteException;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteDraft;
import com.financeengine.filings.api.SiteNotPermittedException;
import com.financeengine.filings.api.SiteRegister;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.internal.document.WebAddress;
import com.financeengine.filings.internal.fetch.FetchException;
import com.financeengine.filings.internal.fetch.Fetcher;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.transaction.support.TransactionOperations;

class OwnerSiteRegister implements SiteRegister {

    private static final Pattern HOST =
            Pattern.compile("(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}");
    private static final int MOST_HOSTS = 10;
    private static final int NOTE_LENGTH = 2000;
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private final Companies companies;
    private final SiteStore store;
    private final Fetcher fetcher;
    private final WorkflowLauncher launcher;
    private final TransactionOperations transaction;
    private final Clock clock;

    OwnerSiteRegister(Companies companies, SiteStore store, Fetcher fetcher, WorkflowLauncher launcher,
            TransactionOperations transaction, Clock clock) {
        this.companies = companies;
        this.store = store;
        this.fetcher = fetcher;
        this.launcher = launcher;
        this.transaction = transaction;
        this.clock = clock;
    }

    @Override
    public Optional<Site> site(UUID companyId) {
        requireCompany(companyId);
        return store.site(companyId);
    }

    @Override
    public Site save(UUID companyId, SiteDraft draft) {
        requireCompany(companyId);
        Site given = checked(companyId, draft);
        return transaction.execute(status -> {
            Site site = merged(store.forUpdate(companyId), given, draft.reactivate());
            store.save(site);
            return site;
        });
    }

    @Override
    public UUID collect(UUID companyId) {
        requireCompany(companyId);
        Site site = store.site(companyId)
                .orElseThrow(() -> new SiteNotPermittedException("The company has no site entry"));
        try {
            // Makes no request; it applies the fetcher's own rules to the entry.
            fetcher.start(SitePermits.of(site));
        } catch (FetchException e) {
            throw new SiteNotPermittedException(e.getMessage());
        }
        return launcher.start(CollectSiteWorkflow.NAME, companyId + ":" + UUID.randomUUID(),
                CollectSiteWorkflow.input(companyId));
    }

    /** The given entry, with what only a later request may set taken from the stored one. */
    private static Site merged(Optional<Site> before, Site given, boolean reactivate) {
        if (before.isEmpty()) {
            return given;
        }
        Site stored = before.get();
        boolean moved = !stored.listingUrl().equals(given.listingUrl())
                || !stored.documentHosts().equals(given.documentHosts());
        boolean blocked = stored.state() == SiteState.BLOCKED && !reactivate;
        return new Site(given.companyId(), given.listingUrl(), given.documentHosts(), given.termsUrl(),
                given.termsReadOn(), given.termsNote(), moved ? null : given.verdict(),
                moved ? null : given.riskAcceptedOn(), blocked ? SiteState.BLOCKED : SiteState.ACTIVE,
                blocked ? stored.blockedReason() : null);
    }

    private Site checked(UUID companyId, SiteDraft draft) {
        require(draft != null, "A site entry is required");
        String listingUrl = address(draft.listingUrl(), "The listing address");
        String termsUrl = isBlank(draft.termsUrl()) ? null : address(draft.termsUrl(), "The terms address");
        String note = isBlank(draft.termsNote()) ? null : draft.termsNote().strip();
        require(note == null || note.length() <= NOTE_LENGTH, "The terms note is too long");
        requireNotFuture(draft.termsReadOn(), "The date the terms were read");
        requireNotFuture(draft.riskAcceptedOn(), "The date the risk was accepted");
        require(draft.verdict() != SiteVerdict.ALLOWED || termsUrl != null && draft.termsReadOn() != null,
                "Terms that were not read do not allow anything: give their address and the date read");
        require(draft.riskAcceptedOn() == null || draft.verdict() == SiteVerdict.UNCLEAR,
                "A risk can be accepted only for unclear terms");
        return new Site(companyId, listingUrl, hosts(draft.documentHosts()), termsUrl, draft.termsReadOn(), note,
                draft.verdict(), draft.riskAcceptedOn(), SiteState.ACTIVE, null);
    }

    private static List<String> hosts(List<String> given) {
        if (given == null) {
            return List.of();
        }
        require(given.size() <= MOST_HOSTS, "At most " + MOST_HOSTS + " document hosts");
        return given.stream().map(host -> {
            String name = host == null ? "" : WebAddress.host(host.strip());
            require(HOST.matcher(name).matches(), "A document host is a plain host name");
            return name;
        }).distinct().sorted().toList();
    }

    private static String address(String text, String what) {
        return WebAddress.https(text)
                .orElseThrow(() -> new InvalidSiteException(what + " must be an HTTPS address"))
                .toString();
    }

    private void requireNotFuture(LocalDate date, String what) {
        require(date == null || !date.isAfter(LocalDate.ofInstant(clock.instant(), ZONE)),
                what + " is in the future");
    }

    private void requireCompany(UUID companyId) {
        if (companies.company(companyId).isEmpty()) {
            throw new CompanyNotFoundException(companyId);
        }
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    private static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new InvalidSiteException(reason);
        }
    }
}
