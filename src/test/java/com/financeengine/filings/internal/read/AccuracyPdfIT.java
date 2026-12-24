package com.financeengine.filings.internal.read;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.filings.api.Accuracy;
import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.statement.StatementStore;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The dry run over what the database keeps: two made-up filings against a made-up XBRL statement. */
@DatabaseTest
@DirtiesContext
class AccuracyPdfIT {

    private static final LocalDate END = LocalDate.of(2025, 3, 31);

    @TempDir
    private static Path data;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.filings.data-dir", data::toString);
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
    }

    @Autowired
    private Reads reads;

    @Autowired
    private Accuracy accuracy;

    @Autowired
    private StatementStore statements;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private EngineRuns runs;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void theDryRunAcceptsAgainstXbrlAndChangesNothing() throws Exception {
        UUID company = companies.add(new CompanyDraft(ReportPdf.COMPANY, Industry.GENERAL, ListingStatus.LISTED,
                null, null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        Path report = data.resolve("report.pdf");
        ReportPdf.save(report);
        Path results = data.resolve("results.pdf");
        ReportPdf.saveResultsInLakhs(results);
        UUID reportId = stored(company, report, "ANNUAL_REPORT");
        // Figures are recorded only with their statement, in one transaction.
        new TransactionTemplate(transactions).executeWithoutResult(status -> answerKey(company, reportId));

        finish(reads.start(reportId, END, Basis.STANDALONE, null));
        finish(reads.start(stored(company, results, "FINANCIAL_RESULTS"), END, Basis.STANDALONE, null));

        AccuracyReport measured = accuracy.report();

        assertThat(measured.switchedOnVersion()).isEmpty();
        assertThat(measured.filesNotRead()).isZero();
        assertThat(measured.versions()).singleElement().satisfies(version -> {
            assertThat(version.readerVersion()).isEqualTo(measured.currentVersion());
            assertThat(version.statements()).isEqualTo(1);
            assertThat(version.statementsAccepted()).isEqualTo(1);
            assertThat(version.figures()).isEqualTo(4);
            assertThat(version.figuresAccepted()).isEqualTo(3);
            // Revenue and cash are right in both filings; the XBRL finance costs are not what they print.
            assertThat(version.reading()).isEqualTo(new AccuracyReport.Counts(4, 2, 2));
            assertThat(version.wrongAccepted()).singleElement()
                    .satisfies(wrong -> assertThat(wrong.item()).isEqualTo(Item.FINANCE_COSTS));
        });
        assertThat(jdbc.sql("select count(*) from filings.statement where accepted_by is not null")
                .query(Integer.class).single()).isZero();
    }

    // In rupees: revenue and cash as printed, finance costs a crore more, and depreciation, which is not printed.
    private void answerKey(UUID company, UUID document) {
        statements.insert(new StatementRecord(UUID.randomUUID(), company, END, 12, Basis.STANDALONE, 1, true, "INR",
                BigDecimal.ONE, document, StatementOrigin.XBRL, null, Instant.parse("2025-05-01T00:00:00Z"),
                StatementStatus.ACCEPTED, List.of(), null,
                List.of(figure(Item.REVENUE, "10000000000"), figure(Item.FINANCE_COSTS, "210000000"),
                        figure(Item.CASH, "1000000000"),
                        figure(Item.DEPRECIATION, "50000000"))),
                null);
    }

    private static FigureRecord figure(Item item, String rupees) {
        return new FigureRecord(item, new BigDecimal(rupees), null, "tag", "context");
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
