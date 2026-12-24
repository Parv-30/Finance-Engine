package com.financeengine.filings.internal.accuracy;

import static com.financeengine.filings.internal.statement.Item.BORROWINGS_LONG;
import static com.financeengine.filings.internal.statement.Item.BORROWINGS_SHORT;
import static com.financeengine.filings.internal.statement.Item.EQUITY;
import static com.financeengine.filings.internal.statement.Item.FINANCE_COSTS;
import static com.financeengine.filings.internal.statement.Item.OTHER_INCOME;
import static com.financeengine.filings.internal.statement.Item.PROFIT_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_BEFORE_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_OWNERS;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static com.financeengine.filings.internal.statement.Item.TAX;
import static com.financeengine.filings.internal.statement.Item.TOTAL_ASSETS;
import static com.financeengine.filings.internal.statement.Item.TOTAL_EXPENSES;
import static com.financeengine.filings.internal.statement.Item.TOTAL_LIABILITIES;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.InboxReport;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReadDetail;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadStarted;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.Reads;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.acceptance.AutoAcceptance;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.MemoryStatementStore;
import com.financeengine.filings.internal.statement.PageMarks;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.SourceDocument;
import com.financeengine.filings.internal.statement.StatementsForTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The checks accept a wrong figure, and the XBRL that shows it is imported afterwards. */
class MeasuredAccuracyImportTest {

    private static final String VERSION = "2-made";
    private static final LocalDate END = LocalDate.of(2025, 3, 31);
    private static final UUID COMPANY = UUID.randomUUID();

    // As MadeFiling has them, but for the finance costs, which are 20 there.
    private static final Object[][] YEAR = {
        {REVENUE, "1000"}, {OTHER_INCOME, "200"}, {TOTAL_EXPENSES, "900"}, {FINANCE_COSTS, "21"},
        {PROFIT_BEFORE_TAX, "300"}, {TAX, "100"}, {PROFIT_AFTER_TAX, "200"}, {PROFIT_OWNERS, "200"},
        {TOTAL_ASSETS, "1000"}, {EQUITY, "600"}, {TOTAL_LIABILITIES, "400"}, {BORROWINGS_LONG, "100"},
        {BORROWINGS_SHORT, "50"}};

    @TempDir
    private Path directory;
    private final MemoryStatementStore store = new MemoryStatementStore();
    private final List<ReadRecord> reads = new ArrayList<>();
    private String isin = "INE000A01010";
    private final Companies companies = new Companies() {
        @Override
        public List<Company> all() {
            return List.of(new Company(COMPANY, "Made Up", Industry.GENERAL, ListingStatus.LISTED,
                    List.of(isin)));
        }

        @Override
        public Optional<Company> company(UUID id) {
            return all().stream().filter(one -> one.id().equals(id)).findFirst();
        }
    };

    @Test
    void xbrlHeldOnlyForDifferingFromWhatTheChecksAcceptedIsStillTheAnswerKey() throws IOException {
        AccuracyReport report = importedAfterTheChecksAccepted(StatementsForTest.soundXbrl());

        assertFinanceCostsCountedWrong(report);
    }

    @Test
    void xbrlThatDiffersIsStillTheAnswerKeyWhateverElseHoldsIt() throws IOException {
        // No short borrowings: held for the missing item as well.
        String lacking = StatementsForTest.soundXbrl().replaceAll("(?m)^.*BorrowingsCurrent.*\\R", "");

        AccuracyReport report = importedAfterTheChecksAccepted(lacking);

        assertThat(store.statements).filteredOn(one -> one.origin() == StatementOrigin.XBRL)
                .singleElement()
                .satisfies(one -> assertThat(one.holdReasons()).hasSizeGreaterThan(1));
        assertFinanceCostsCountedWrong(report);
    }

    @Test
    void xbrlOfAnotherCompanyIsNoAnswerKey() throws IOException {
        isin = "XX0000000009";

        AccuracyReport report = importedAfterTheChecksAccepted(StatementsForTest.soundXbrl());

        assertThat(report.yearsHeldXbrl()).isEqualTo(1);
        assertThat(report.versions()).isEmpty();
    }

    private AccuracyReport importedAfterTheChecksAccepted(String xbrl) throws IOException {
        Path file = Files.writeString(directory.resolve("filing.xml"), xbrl);
        var service = StatementsForTest.of(store, companies, new AutoAcceptance(store, VERSION), new OneFile(file));
        offer(service, "filed", DocumentKind.OTHER, END.minusYears(1));
        offer(service, "results", DocumentKind.FINANCIAL_RESULTS, END);
        offer(service, "annual", DocumentKind.ANNUAL_REPORT, END);
        assertThat(store.statements).anyMatch(one -> one.status() == StatementStatus.ACCEPTED);

        List<StatementRecord> imported = service.review().readXbrl(document("xbrl", DocumentKind.OTHER));

        assertThat(imported).singleElement()
                .satisfies(one -> assertThat(one.status()).isEqualTo(StatementStatus.HELD));
        return new MeasuredAccuracy(companies, new Stored(), store, VERSION, VERSION).report();
    }

    private static void assertFinanceCostsCountedWrong(AccuracyReport report) {
        assertThat(report.yearsHeldXbrl()).isZero();
        assertThat(report.versions()).singleElement()
                .satisfies(version -> assertThat(version.wrongAccepted()).singleElement().satisfies(wrong -> {
                    assertThat(wrong.item().name()).isEqualTo("FINANCE_COSTS");
                    assertThat(wrong.byChecks()).isTrue();
                }));
    }

    private UUID document(String content, DocumentKind kind) {
        UUID id = UUID.randomUUID();
        store.addDocument(new SourceDocument(id, COMPANY, null, content, kind), content);
        return id;
    }

    // The year before prints the same figures: its own are what this year's previous column repeats.
    private void offer(StatementsForTest.Service service, String content, DocumentKind kind, LocalDate end) {
        UUID document = document(content, kind);
        List<PdfReading.Figure> figures = new ArrayList<>();
        for (Object[] row : YEAR) {
            Item item = (Item) row[0];
            BigDecimal value = new BigDecimal((String) row[1]);
            figures.add(new PdfReading.Figure(item, value, value, 1, true,
                    item == BORROWINGS_LONG || item == BORROWINGS_SHORT));
        }
        UUID id = UUID.randomUUID();
        service.pdf().offer(new PdfReading(id, document, end,
                com.financeengine.filings.internal.statement.Basis.CONSOLIDATED, VERSION,
                new BigDecimal("10000000"), figures, List.of(), true,
                List.of(new PageMarks(1, Set.of(content + " line"), Set.of(content + " figure")))));
        UUID statement = store.statements.stream()
                .filter(one -> one.documentId().equals(document))
                .map(StatementRecord::id)
                .findFirst()
                .orElse(null);
        reads.addFirst(new ReadRecord(id, document, end, Basis.CONSOLIDATED, null, ReadStatus.HELD, List.of(),
                VERSION, null, Instant.EPOCH, statement));
    }

    private class Stored implements Reads {

        @Override
        public List<ReadRecord> reads(int limit) {
            return reads;
        }

        @Override
        public ReadStarted start(UUID documentId, LocalDate periodEnd, Basis basis, ReadPages pages) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ReadDetail read(UUID id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String sheet(UUID readId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public byte[] pageImage(UUID documentId, int page) {
            throw new UnsupportedOperationException();
        }
    }

    /** Every document has the one file's content. */
    private record OneFile(Path file) implements Documents {

        @Override
        public DocumentContent content(UUID id) {
            return new DocumentContent(file, "filing.xml");
        }

        @Override
        public List<DocumentRecord> documents(UUID companyId, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public DocumentRecord update(UUID id, DocumentUpdate update) {
            throw new UnsupportedOperationException();
        }

        @Override
        public DocumentRecord addAddress(UUID companyId, String url) {
            throw new UnsupportedOperationException();
        }

        @Override
        public InboxReport scanInbox() {
            throw new UnsupportedOperationException();
        }
    }
}
