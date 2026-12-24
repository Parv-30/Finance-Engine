package com.financeengine.filings.internal.site;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunDetail;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.SiteDraft;
import com.financeengine.filings.api.SiteRegister;
import com.financeengine.filings.api.SiteState;
import com.financeengine.filings.api.SiteVerdict;
import com.financeengine.filings.internal.fetch.Fetcher;
import com.financeengine.filings.internal.fetch.LocalFetch;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The workflow run by the engine, against a made-up site on this machine. */
@DatabaseTest
@DirtiesContext
class CollectSiteIT {

    @TempDir
    private static Path data;

    private static LocalFetch web;

    @TestConfiguration(proxyBeanMethods = false)
    static class LocalWeb {

        @Bean
        @Primary
        Fetcher localFetcher() {
            return web.fetcher();
        }
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.filings.data-dir", data::toString);
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
    }

    @BeforeAll
    static void startSite() {
        web = new LocalFetch(data, true);
    }

    @AfterAll
    static void stopSite() {
        web.close();
    }

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private SiteRegister sites;

    @Autowired
    private Documents documents;

    @Autowired
    private EngineRuns runs;

    private UUID company;

    @BeforeEach
    void seed() {
        company = companies.add(new CompanyDraft("Made Up", Industry.GENERAL, ListingStatus.LISTED, null, null,
                List.of(new CompanyIsin("XX0000000001", null)))).id();
        sites.save(company, new SiteDraft("https://investor.example/reports", List.of(), null, null, null,
                SiteVerdict.UNCLEAR, LocalDate.of(2026, 1, 1), false));
        web.requests().clear();
        web.page("investor.example/reports", "<a href=\"/1.pdf\">1</a><a href=\"/2.pdf\">2</a>");
        web.file("investor.example/1.pdf", "%PDF 1");
        web.file("investor.example/2.pdf", "%PDF 2");
    }

    @Test
    void aRunStoresTheDocumentsAndASecondAddsNothing() throws InterruptedException {
        assertThat(await(sites.collect(company)).run().status()).isEqualTo(RunStatus.SUCCEEDED);
        assertThat(await(sites.collect(company)).run().status()).isEqualTo(RunStatus.SUCCEEDED);

        assertThat(documents.documents(company, 10)).hasSize(2)
                .allSatisfy(document -> assertThat(document.status()).isEqualTo(DocumentStatus.STORED));
        assertThat(web.requests()).hasSize(6);
    }

    @Test
    void aRefusalFailsTheRunAndLeavesTheEntryBlockedWithWhatWasStored() throws InterruptedException {
        web.status("investor.example/2.pdf", 403);

        RunDetail run = await(sites.collect(company));

        assertThat(run.run().status()).isEqualTo(RunStatus.FAILED);
        assertThat(run.steps().getLast().attempts()).hasSize(1);
        assertThat(sites.site(company).orElseThrow().state()).isEqualTo(SiteState.BLOCKED);
        assertThat(documents.documents(company, 10)).extracting(DocumentRecord::status)
                .containsExactlyInAnyOrder(DocumentStatus.STORED, DocumentStatus.LISTED);
    }

    private RunDetail await(UUID runId) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (true) {
            RunDetail run = runs.run(runId).orElseThrow();
            if (run.run().status() != RunStatus.RUNNING) {
                return run;
            }
            assertThat(System.nanoTime()).as("run %s did not end", runId).isLessThan(deadline);
            Thread.sleep(50);
        }
    }
}
