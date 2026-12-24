package com.financeengine.filings.internal.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.DocumentConflictException;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.support.DatabaseTest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Made-up rows. */
@DatabaseTest
class SiteDocumentStoreIT {

    private static final Instant NOW = Instant.parse("2026-12-24T10:00:00Z");
    private static final String URL = "https://investor.example/a.pdf";
    private static final String SHA = "a".repeat(64);

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private SiteStore sites;

    @Autowired
    private DocumentStore documents;

    private UUID company;

    @BeforeEach
    void seed() {
        company = companies.add(new CompanyDraft("Made Up", Industry.GENERAL, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin("XX0000000001", null)))).id();
    }

    @Test
    void aSiteEntryIsKeptReplacedAndBlocked() {
        Site site = new Site(company, "https://investor.example/r", List.of("a.example", "b.example"),
                "https://investor.example/terms", LocalDate.of(2026, 12, 1), "silent", SiteVerdict.UNCLEAR,
                LocalDate.of(2026, 12, 2), SiteState.ACTIVE, null);
        sites.save(site);
        assertThat(sites.site(company)).contains(site);

        Site bare = new Site(company, "https://investor.example/r", List.of(), null, null, null, null, null,
                SiteState.ACTIVE, null);
        sites.save(bare);
        assertThat(sites.site(company)).contains(bare);

        sites.block(company, "refused");
        assertThat(sites.site(company).orElseThrow().state()).isEqualTo(SiteState.BLOCKED);
        assertThat(sites.site(company).orElseThrow().blockedReason()).isEqualTo("refused");
    }

    @Test
    void theSameAddressOrInboxContentIsAddedOnce() {
        assertThat(documents.addListed(company, URL, "a.pdf", NOW)).isTrue();
        assertThat(documents.addListed(company, URL, "a.pdf", NOW)).isFalse();
        assertThat(documents.addFromInbox(company, SHA, "x.pdf", NOW)).isTrue();
        assertThat(documents.addFromInbox(company, SHA, "y.pdf", NOW)).isFalse();

        assertThat(documents.documents(company, 10)).hasSize(2);
        assertThat(documents.holds(company, SHA)).isTrue();
        assertThat(documents.holds(company, "b".repeat(64))).isFalse();
    }

    @Test
    void aListedDocumentIsTriedThenStoredAndKeepsItsAddress() {
        documents.addListed(company, URL, "a.pdf", NOW);
        documents.addListed(company, URL + "?2", "b.pdf", NOW);
        UUID first = documents.pending(company).getFirst().id();

        documents.markTried(first, NOW, "status 500");
        assertThat(documents.pending(company)).extracting(DocumentRecord::id).last().isEqualTo(first);

        documents.markStored(first, SHA, NOW);
        documents.markStored(first, "b".repeat(64), NOW);
        documents.update(first, DocumentKind.ANNUAL_REPORT, LocalDate.of(2026, 6, 1),
                "https://investor.example/other.pdf");

        DocumentRecord stored = documents.document(first).orElseThrow();
        assertThat(stored.status()).isEqualTo(DocumentStatus.STORED);
        assertThat(stored.sha256()).isEqualTo(SHA);
        assertThat(stored.url()).isEqualTo(URL);
        assertThat(stored.problem()).isNull();
        assertThat(stored.kind()).isEqualTo(DocumentKind.ANNUAL_REPORT);
        assertThat(documents.pending(company)).hasSize(1);
    }

    @Test
    void anAddressAnotherDocumentHasIsAConflict() {
        documents.addListed(company, URL, "a.pdf", NOW);
        documents.addListed(company, URL + "?2", "b.pdf", NOW);
        UUID second = documents.pending(company).getLast().id();

        assertThatThrownBy(() -> documents.update(second, DocumentKind.OTHER, null, URL))
                .isInstanceOf(DocumentConflictException.class);
    }
}
