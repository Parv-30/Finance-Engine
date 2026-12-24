package com.financeengine.filings.internal.read;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidReadException;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReadConflictException;
import com.financeengine.filings.api.ReadDetail;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadNotFoundException;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.api.StatementStatus;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** The read workflow run by the engine, on a made-up report. */
@DatabaseTest
@DirtiesContext
class ReadPdfIT {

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
    private StatementReview review;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private EngineRuns runs;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private JdbcClient jdbc;

    private UUID company;
    private UUID document;

    @BeforeEach
    void seed() throws IOException {
        company = companies.add(new CompanyDraft(ReportPdf.COMPANY, Industry.GENERAL, ListingStatus.LISTED, null,
                null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        Path made = data.resolve("made.pdf");
        ReportPdf.save(made);
        document = stored(made);
    }

    @Test
    void aReadStoresItsLinesAndAHeldStatementThatPointsBackAtIt() throws InterruptedException {
        ReadDetail read = finished(reads.start(document, END, Basis.STANDALONE, null));

        assertThat(read.read().status()).isEqualTo(ReadStatus.HELD);
        assertThat(read.read().pages()).isEqualTo(new ReadPages(List.of(1), List.of(2)));
        assertThat(read.read().readerVersion()).isNotBlank();
        assertThat(read.lines()).filteredOn(line -> line.item() == Item.REVENUE).singleElement()
                .satisfies(line -> {
                    assertThat(line.page()).isEqualTo(2);
                    assertThat(line.value()).isEqualByComparingTo("1000");
                    assertThat(line.unitScale()).isEqualByComparingTo("10000000");
                    assertThat(line.previousToken()).isEqualTo("900.00");
                    assertThat(line.text()).contains("Revenue from operations");
                });
        assertThat(read.lines()).extracting(ReadLine::item).containsNull();
        StatementRecord statement = review.statements(company, 10).getFirst();
        assertThat(statement.id()).isEqualTo(read.read().statementId());
        assertThat(statement.status()).isEqualTo(StatementStatus.HELD);
        assertThat(statement.origin()).isEqualTo(StatementOrigin.PDF);
        assertThat(statement.figures()).isNotEmpty().allSatisfy(figure -> assertThat(figure.page()).isPositive());
        assertThat(reads.reads(10)).containsExactly(read.read());
    }

    @Test
    void readingAgainAddsNoSecondStatement() throws InterruptedException {
        finished(reads.start(document, END, Basis.STANDALONE, null));

        ReadDetail again = finished(
                reads.start(document, END, Basis.STANDALONE, new ReadPages(List.of(1), List.of(2))));

        assertThat(again.read().status()).isEqualTo(ReadStatus.UNCHANGED);
        assertThat(again.read().statementId()).isNull();
        assertThat(review.statements(company, 10)).hasSize(1);
    }

    @Test
    void theOwnerAcceptsAHeldStatementAndItIsMarkedAsTheirs() throws InterruptedException {
        UUID statement = finished(reads.start(document, END, Basis.STANDALONE, null)).read().statementId();

        review.accept(statement, "as printed");

        assertThat(review.statements(company, 10).getFirst().acceptedBy()).isEqualTo(AcceptedBy.OWNER);
        assertThat(jdbc.sql("select accepted_by from filings.statement where id = ?").param(statement)
                .query(String.class).single()).isEqualTo("OWNER");
        assertThatThrownBy(() -> jdbc.sql("update filings.statement set read_id = null").update())
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aBasisWithNoPagesReadsNothing() throws InterruptedException {
        ReadDetail read = finished(reads.start(document, END, Basis.CONSOLIDATED, null));

        assertThat(read.read().status()).isEqualTo(ReadStatus.NOTHING);
        assertThat(read.read().problems()).anyMatch(problem -> problem.contains("no balance sheet page"));
        assertThat(review.statements(company, 10)).isEmpty();
    }

    @Test
    void aPageThatIsNotThereReadsNothing() throws InterruptedException {
        ReadDetail read = finished(
                reads.start(document, END, Basis.STANDALONE, new ReadPages(List.of(9), List.of())));

        assertThat(read.read().status()).isEqualTo(ReadStatus.NOTHING);
        assertThat(read.read().problems()).containsExactly("the file has no page 9");
    }

    @Test
    void anEncryptedFileFailsTheReadAndBlocksNoLaterOne() throws Exception {
        Path locked = data.resolve("locked.pdf");
        ReportPdf.save(locked, true);

        ReadDetail read = finished(reads.start(stored(locked), END, Basis.STANDALONE, null));

        assertThat(read.read().status()).isEqualTo(ReadStatus.FAILED);
        assertThat(read.read().problems()).containsExactly("the PDF was refused: encrypted");
        assertThat(finished(reads.start(document, END, Basis.STANDALONE, null)).read().status())
                .isEqualTo(ReadStatus.HELD);
    }

    @Test
    void whatCannotBeReadIsRefusedAtOnce() throws Exception {
        Path text = data.resolve("notes.txt");
        Files.writeString(text, "not a PDF");
        UUID notPdf = stored(text);

        assertThatThrownBy(() -> reads.start(notPdf, END, Basis.STANDALONE, null))
                .isInstanceOf(ReadConflictException.class);
        assertThatThrownBy(() -> reads.start(UUID.randomUUID(), END, Basis.STANDALONE, null))
                .isInstanceOf(DocumentNotFoundException.class);
        assertThatThrownBy(() -> reads.start(document, LocalDate.of(2100, 3, 31), Basis.STANDALONE, null))
                .isInstanceOf(InvalidReadException.class);
        assertThatThrownBy(() -> reads.start(document, END, Basis.STANDALONE,
                new ReadPages(List.of(0), List.of()))).isInstanceOf(InvalidReadException.class);
        assertThatThrownBy(() -> reads.start(document, END, Basis.STANDALONE,
                new ReadPages(List.of(), List.of()))).isInstanceOf(InvalidReadException.class);
        assertThatThrownBy(() -> reads.read(UUID.randomUUID())).isInstanceOf(ReadNotFoundException.class);
        assertThat(reads.reads(10)).isEmpty();
    }

    @Test
    void theSheetOfAReadingImportsAsItIs() throws Exception {
        UUID read = finished(reads.start(document, END, Basis.STANDALONE, null)).read().id();
        Files.createDirectories(data.resolve("inbox"));
        Path sheet = data.resolve("inbox").resolve("reading.csv");
        Files.writeString(sheet, reads.sheet(read));

        try {
            assertThat(review.importSheets().rejected()).isEmpty();
        } finally {
            Files.delete(sheet);
        }

        assertThat(review.statements(company, 10))
                .extracting(StatementRecord::origin)
                .containsExactlyInAnyOrder(StatementOrigin.PDF, StatementOrigin.SHEET);
    }

    @Test
    void aRunThatNamesNoReadSucceedsAndChangesNothing() throws InterruptedException {
        awaitSuccess(launcher.start("filings.read-pdf", "manual:" + UUID.randomUUID(), "{}"));

        assertThat(reads.reads(10)).isEmpty();
    }

    private ReadDetail finished(ReadStarted started) throws InterruptedException {
        awaitSuccess(started.runId());
        return reads.read(started.readId());
    }

    private void awaitSuccess(UUID runId) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (runs.run(runId).orElseThrow().run().status() == RunStatus.RUNNING) {
            assertThat(System.nanoTime()).as("the run did not end").isLessThan(deadline);
            Thread.sleep(50);
        }
        assertThat(runs.run(runId).orElseThrow().run().status()).isEqualTo(RunStatus.SUCCEEDED);
    }

    private UUID stored(Path file) throws IOException {
        String sha256;
        try {
            sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        Files.copy(file, data.resolve(sha256), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into filings.document
                    (id, company_id, sha256, source, original_name, kind, status, first_seen_at, stored_at)
                values (?, ?, ?, 'INBOX', 'made-up.pdf', 'ANNUAL_REPORT', 'STORED', now(), now())
                """)
                .params(id, company, sha256)
                .update();
        return id;
    }
}
