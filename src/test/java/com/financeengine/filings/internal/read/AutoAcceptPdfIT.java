package com.financeengine.filings.internal.read;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.extract.ReaderRules;
import com.financeengine.filings.internal.extract.StatementReader;
import com.financeengine.filings.internal.statement.ReportingKind;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** With the switch on: a made-up annual report and results filing confirm each other. */
@DatabaseTest
@DirtiesContext
class AutoAcceptPdfIT {

    private static final LocalDate END = LocalDate.of(2025, 3, 31);

    @TempDir
    private static Path data;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.filings.data-dir", data::toString);
        registry.add("finance.filings.auto-accept-reader-version", AutoAcceptPdfIT::version);
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
    }

    @Autowired
    private Reads reads;

    @Autowired
    private StatementReview review;

    @Autowired
    private Financials financials;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private EngineRuns runs;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theSecondDocumentAcceptsAStatementAndTheOwnerCanRejectIt() throws Exception {
        UUID company = companies.add(new CompanyDraft(ReportPdf.COMPANY, Industry.GENERAL, ListingStatus.LISTED,
                null, null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        Path report = data.resolve("report.pdf");
        ReportPdf.save(report);
        Path results = data.resolve("results.pdf");
        ReportPdf.saveResultsInLakhs(results);

        finish(reads.start(stored(company, report, "ANNUAL_REPORT"), END, Basis.STANDALONE, null));
        assertThat(financials.annual(company, Basis.STANDALONE, LocalDate.of(2100, 1, 1))).isEmpty();
        finish(reads.start(stored(company, results, "FINANCIAL_RESULTS"), END, Basis.STANDALONE, null));

        assertThat(financials.annual(company, Basis.STANDALONE, LocalDate.of(2100, 1, 1))).singleElement()
                .satisfies(statement -> assertThat(statement.acceptedByOwner()).isFalse());
        assertThat(jdbc.sql("select evidence from filings.statement where accepted_by = 'CHECKS'")
                .query(String.class).single()).contains("finance_costs: equals the reading");
        UUID accepted = jdbc.sql("select id from filings.statement where accepted_by = 'CHECKS'")
                .query(UUID.class).single();

        assertThat(review.statements(company, 10)).filteredOn(one -> one.id().equals(accepted)).singleElement()
                .satisfies(one -> {
                    assertThat(one.acceptedBy()).isEqualTo(AcceptedBy.CHECKS);
                    assertThat(one.evidence()).anyMatch(line -> line.startsWith("finance_costs: equals the reading"));
                });

        assertThat(review.reject(accepted, "not right").status()).isEqualTo(StatementStatus.REJECTED);
        assertThat(financials.annual(company, Basis.STANDALONE, LocalDate.of(2100, 1, 1))).isEmpty();
    }

    @Test
    void aStampedCopyFiledAsResultsConfirmsNothing() throws Exception {
        UUID company = companies.add(new CompanyDraft(ReportPdf.COMPANY, Industry.GENERAL, ListingStatus.LISTED,
                null, null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        Path report = data.resolve("original.pdf");
        ReportPdf.save(report);
        Path copy = data.resolve("copy.pdf");
        ReportPdf.saveStampedCopy(copy);

        finish(reads.start(stored(company, report, "ANNUAL_REPORT"), END, Basis.STANDALONE, null));
        finish(reads.start(stored(company, copy, "FINANCIAL_RESULTS"), END, Basis.STANDALONE, null));

        assertThat(review.statements(company, 10)).hasSize(2)
                .allSatisfy(statement -> assertThat(statement.status()).isEqualTo(StatementStatus.HELD));
    }

    private static String version() {
        return new StatementReader(ReaderRules.load())
                .read(ReportingKind.GENERAL, END, "none", List.of())
                .readerVersion();
    }

    private void finish(ReadStarted started) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (runs.run(started.runId()).orElseThrow().run().status() == RunStatus.RUNNING) {
            assertThat(System.nanoTime()).as("the run did not end").isLessThan(deadline);
            Thread.sleep(50);
        }
        assertThat(runs.run(started.runId()).orElseThrow().run().status()).isEqualTo(RunStatus.SUCCEEDED);
    }

    private UUID stored(UUID company, Path file, String kind) throws IOException, NoSuchAlgorithmException {
        String sha256 = HexFormat.of()
                .formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        Files.copy(file, data.resolve(sha256), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into filings.document
                    (id, company_id, sha256, source, original_name, kind, status, first_seen_at, stored_at)
                values (?, ?, ?, 'INBOX', 'made-up.pdf', ?, 'STORED', now(), now())
                """)
                .params(id, company, sha256, kind)
                .update();
        return id;
    }
}
