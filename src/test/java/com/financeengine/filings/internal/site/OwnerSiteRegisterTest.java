package com.financeengine.filings.internal.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidSiteException;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteDraft;
import com.financeengine.filings.api.SiteNotPermittedException;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.internal.fetch.LocalFetch;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.transaction.support.TransactionOperations;

class OwnerSiteRegisterTest {

    private static final UUID COMPANY = UUID.randomUUID();
    private static final String URL = "https://investor.example/reports";
    private static final LocalDate READ = LocalDate.of(2026, 12, 1);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T10:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path dataDir;

    private final MemorySiteStore store = new MemorySiteStore();
    private final List<String> started = new ArrayList<>();
    private LocalFetch web;
    private OwnerSiteRegister register;

    @BeforeEach
    void start() {
        web = new LocalFetch(dataDir, true);
        register = register(web);
    }

    @AfterEach
    void stop() {
        web.close();
    }

    @Test
    void keepsAnEntry() {
        assertThat(register.site(COMPANY)).isEmpty();

        Site saved = register.save(COMPANY, new SiteDraft(URL, List.of("Static.Investor.Example."),
                "https://investor.example/terms", READ, " silent ", SiteVerdict.UNCLEAR, READ, false));

        assertThat(saved).isEqualTo(new Site(COMPANY, URL, List.of("static.investor.example"),
                "https://investor.example/terms", READ, "silent", SiteVerdict.UNCLEAR, READ, SiteState.ACTIVE, null));
        assertThat(register.site(COMPANY)).contains(saved);
    }

    @Test
    void aNewListingAddressOrDocumentHostClearsTheVerdict() {
        register.save(COMPANY, unclear(URL, List.of()));

        Site moved = register.save(COMPANY, unclear(URL + "/new", List.of()));
        assertThat(moved.verdict()).isNull();
        assertThat(moved.riskAcceptedOn()).isNull();

        register.save(COMPANY, unclear(URL + "/new", List.of()));
        Site hosted = register.save(COMPANY, unclear(URL + "/new", List.of("files.example")));
        assertThat(hosted.verdict()).isNull();

        assertThat(register.save(COMPANY, unclear(URL + "/new", List.of("files.example"))).verdict())
                .isEqualTo(SiteVerdict.UNCLEAR);
    }

    @Test
    void aBlockedEntryStaysBlockedUntilTheOwnerReactivatesIt() {
        register.save(COMPANY, unclear(URL, List.of()));
        store.block(COMPANY, "refused");

        Site edited = register.save(COMPANY, unclear(URL + "/new", List.of()));
        assertThat(edited.state()).isEqualTo(SiteState.BLOCKED);
        assertThat(edited.blockedReason()).isEqualTo("refused");

        Site reactivated = register.save(COMPANY,
                new SiteDraft(URL + "/new", List.of(), null, null, null, null, null, true));
        assertThat(reactivated.state()).isEqualTo(SiteState.ACTIVE);
        assertThat(reactivated.blockedReason()).isNull();
    }

    @Test
    void refusesAnUnacceptableEntry() {
        for (String url : new String[] {null, "", "http://investor.example/r", "https:///r", "not an address",
            "https://me@investor.example/r", "https://investor.example/" + "x".repeat(2000)}) {
            refused(new SiteDraft(url, List.of(), null, null, null, null, null, false));
        }
        for (String host : new String[] {"", "https://files.example", "files.example/path", "a b"}) {
            refused(new SiteDraft(URL, List.of(host), null, null, null, null, null, false));
        }
        // Allowed only for terms that were read.
        refused(new SiteDraft(URL, List.of(), null, null, null, SiteVerdict.ALLOWED, null, false));
        refused(new SiteDraft(URL, List.of(), URL, null, null, SiteVerdict.ALLOWED, null, false));
        // A risk can be accepted only for unclear terms.
        refused(new SiteDraft(URL, List.of(), URL, READ, null, SiteVerdict.FORBIDDEN, READ, false));
        refused(new SiteDraft(URL, List.of(), null, READ.plusYears(1), null, null, null, false));
        refused(new SiteDraft(URL, List.of(), null, null, null, SiteVerdict.UNCLEAR, READ.plusYears(1), false));
        assertThat(register.site(COMPANY)).isEmpty();
    }

    @Test
    void anUnknownCompanyIsNotFound() {
        assertThatThrownBy(() -> register.site(UUID.randomUUID())).isInstanceOf(CompanyNotFoundException.class);
        assertThatThrownBy(() -> register.save(UUID.randomUUID(), unclear(URL, List.of())))
                .isInstanceOf(CompanyNotFoundException.class);
        assertThatThrownBy(() -> register.collect(UUID.randomUUID())).isInstanceOf(CompanyNotFoundException.class);
    }

    @Test
    void collectStartsARunForAPermittedEntry() {
        register.save(COMPANY, unclear(URL, List.of()));

        register.collect(COMPANY);

        assertThat(started).containsExactly("filings.collect-site {\"companyId\":\"" + COMPANY + "\"}");
        assertThat(web.requests()).isEmpty();
    }

    @Test
    void collectStartsNothingForAnEntryThatDoesNotPermitFetching() {
        assertNotCollected();
        register.save(COMPANY, new SiteDraft(URL, List.of(), null, null, null, SiteVerdict.UNCLEAR, null, false));
        assertNotCollected();
        register.save(COMPANY, unclear("https://www.bseindia.com/r", List.of()));
        register.save(COMPANY, unclear("https://www.bseindia.com/r", List.of()));
        assertNotCollected();
        register.save(COMPANY, unclear(URL, List.of()));
        register.save(COMPANY, unclear(URL, List.of()));
        store.block(COMPANY, "refused");
        assertNotCollected();
        assertThat(started).isEmpty();
    }

    @Test
    void collectStartsNothingWithScrapingOff() {
        try (LocalFetch off = new LocalFetch(dataDir, false)) {
            register = register(off);
            register.save(COMPANY, unclear(URL, List.of()));

            assertNotCollected();
        }
    }

    private void assertNotCollected() {
        assertThatThrownBy(() -> register.collect(COMPANY)).isInstanceOf(SiteNotPermittedException.class);
    }

    private void refused(SiteDraft draft) {
        assertThatThrownBy(() -> register.save(COMPANY, draft)).isInstanceOf(InvalidSiteException.class);
    }

    private static SiteDraft unclear(String url, List<String> hosts) {
        return new SiteDraft(url, hosts, null, null, null, SiteVerdict.UNCLEAR, READ, false);
    }

    private OwnerSiteRegister register(LocalFetch fetch) {
        Company company = new Company(COMPANY, "Made Up", Industry.GENERAL, ListingStatus.LISTED,
                List.of("XX0000000001"));
        Companies companies = new Companies() {
            @Override
            public List<Company> all() {
                return List.of(company);
            }

            @Override
            public Optional<Company> company(UUID id) {
                return all().stream().filter(one -> one.id().equals(id)).findFirst();
            }
        };
        return new OwnerSiteRegister(companies, store, fetch.fetcher(), (name, key, input) -> {
            started.add(name + " " + input);
            return UUID.randomUUID();
        }, TransactionOperations.withoutTransaction(), CLOCK);
    }
}
