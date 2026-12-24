package com.financeengine.filings.internal.statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.CompanyRecord;
import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.internal.acceptance.AutoAcceptance;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.InboxReport;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidStatementException;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.SheetImportReport;
import com.financeengine.filings.api.Statement;
import com.financeengine.filings.api.StatementConflictException;
import com.financeengine.filings.api.StatementNotFoundException;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.support.TransactionOperations;

/** Made-up companies and figures. */
class StatementsTest {

    private static final UUID COMPANY = new UUID(0, 2);
    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final String ISIN = "XX0000000001";
    private static final String SHA = "a".repeat(64);
    private static final UUID SECOND_COMPANY = new UUID(0, 1);
    private static final String SECOND_ISIN = "XX0000000002";
    private static final String NEW_SHA = "c".repeat(64);
    // Already the 25th in India.
    private static final Instant NOW = Instant.parse("2026-12-24T20:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 25);
    private static final String HEADER =
            "isin,period_end,basis,audited,unit_scale,item,value,page,document_sha256,published_on";

    @TempDir
    Path dataDir;

    private final MemoryStatementStore store = new MemoryStatementStore();
    private Industry industry = Industry.GENERAL;
    private Path stored;
    private String symbol = "MADEUP";
    private Statements statements;
    private Companies companiesOfTest;

    @BeforeEach
    void start() throws IOException {
        Files.createDirectory(dataDir.resolve("inbox"));
        stored = dataDir.resolve("stored.xml");
        store.addDocument(new SourceDocument(DOCUMENT, COMPANY, null, "x", DocumentKind.UNKNOWN), SHA);
        companiesOfTest = new Companies() {
            @Override
            public List<Company> all() {
                return List.of(
                        new Company(COMPANY, "Made Up", industry, ListingStatus.LISTED,
                                List.of(ISIN, "INE000A01010")),
                        new Company(SECOND_COMPANY, "Second", industry, ListingStatus.LISTED,
                                List.of(SECOND_ISIN)));
            }

            @Override
            public Optional<Company> company(UUID id) {
                return all().stream().filter(one -> one.id().equals(id)).findFirst();
            }
        };
        statements = new Statements(store, companiesOfTest, new Symbols(), new OneFile(), dataDir,
                TransactionOperations.withoutTransaction(), new AutoAcceptance(store, ""),
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void aSoundSheetIsAcceptedAndReadInRupeesWithUnknownsAbsent() {
        SheetImportReport report = importing(sheet("2026-03-31", values("revenue", "1000")));

        assertThat(report).isEqualTo(new SheetImportReport(1, 0, 0, List.of()));
        Statement statement = annual(TODAY).get(0);
        assertThat(statement.periodEnd()).isEqualTo(LocalDate.of(2026, 3, 31));
        assertThat(statement.revision()).isEqualTo(1);
        assertThat(statement.audited()).isTrue();
        assertThat(statement.currency()).isEqualTo("INR");
        assertThat(statement.acceptedByOwner()).isFalse();
        assertThat(statement.knownFrom()).isEqualTo(TODAY);
        assertThat(statement.rupees().get(com.financeengine.filings.api.Item.REVENUE)).isEqualByComparingTo("10000000000");
        // Per share figures are not scaled; a zero is a figure and an absent item is not.
        assertThat(statement.rupees().get(com.financeengine.filings.api.Item.EPS_BASIC)).isEqualByComparingTo("12.5");
        assertThat(statement.rupees().get(com.financeengine.filings.api.Item.CASH)).isEqualByComparingTo("0");
        assertThat(statement.rupees()).doesNotContainKey(com.financeengine.filings.api.Item.DEPRECIATION);
        StatementRecord record = statements.statements(COMPANY, 10).get(0);
        assertThat(record.origin()).isEqualTo(StatementOrigin.SHEET);
        assertThat(record.documentId()).isEqualTo(DOCUMENT);
        assertThat(record.months()).isEqualTo(12);
        assertThat(record.figures())
                .contains(new FigureRecord(com.financeengine.filings.api.Item.REVENUE, new BigDecimal("1000"), 7, null, null));
        assertThat(statements.hasHeld(COMPANY)).isFalse();
    }

    @Test
    void anIdenticalImportAddsNothingAndOtherValuesAreTheNextRevision() {
        String first = sheet("2026-03-31", values("revenue", "1000"));
        importing(first);

        assertThat(importing(first)).isEqualTo(new SheetImportReport(0, 1, 0, List.of()));
        // The same number written otherwise.
        assertThat(importing(sheet("2026-03-31", values("revenue", "1000.00"))).unchanged()).isEqualTo(1);
        assertThat(importing(sheet("2026-03-31", restated())).added()).isEqualTo(1);
        // The older values again do not undo the restatement.
        assertThat(importing(first).unchanged()).isEqualTo(1);
        assertThat(store.statements).extracting(StatementRecord::revision).containsExactly(1, 2);
        assertThat(annual(TODAY)).extracting(Statement::revision).containsExactly(2);
    }

    @Test
    void aNewlyFiledDocumentCanPutBackEarlierValues() {
        importing(sheet("2026-03-31", values("revenue", "1000")));
        importing(sheet("2026-03-31", restated()));
        store.addDocument(new SourceDocument(UUID.randomUUID(), COMPANY, null, "x", DocumentKind.UNKNOWN), NEW_SHA);

        SheetImportReport report =
                importing(sheet("2026-03-31", values("revenue", "1000")).replace(SHA, NEW_SHA));

        assertThat(report.added()).isEqualTo(1);
        assertThat(annual(TODAY)).singleElement().satisfies(statement -> {
            assertThat(statement.revision()).isEqualTo(3);
            assertThat(statement.rupees().get(com.financeengine.filings.api.Item.REVENUE))
                    .isEqualByComparingTo("10000000000");
        });
    }

    @Test
    void theSameFiguresAuditedAreANewRevision() {
        String audited = sheet("2026-03-31", values("revenue", "1000"));
        importing(audited.replace(",true,", ",false,"));

        assertThat(importing(audited).added()).isEqualTo(1);
        assertThat(annual(TODAY)).extracting(Statement::audited).containsExactly(true);
    }

    @Test
    void anotherPublicationDateIsANewRevisionButNoneGivenMatchesAny() {
        importing(sheet("2025-03-31", values("revenue", "1000")));

        assertThat(importing(sheet("2025-03-31", values("revenue", "1000"), "2025-05-10")).added()).isEqualTo(1);
        // A date the owner puts on the document afterwards must not bring an old file back.
        store.documents.set(0, new SourceDocument(DOCUMENT, COMPANY, LocalDate.of(2025, 6, 1), "x", DocumentKind.UNKNOWN));
        assertThat(importing(sheet("2025-03-31", values("revenue", "1000"))).unchanged()).isEqualTo(1);
    }

    @Test
    void companiesAreLockedInTheOrderOfTheirIds() {
        store.addDocument(new SourceDocument(UUID.randomUUID(), SECOND_COMPANY, null, "x", DocumentKind.UNKNOWN), NEW_SHA);
        String first = sheet("2026-03-31", values("revenue", "1000"));
        String second = first.substring(HEADER.length() + 1).replace(ISIN, SECOND_ISIN).replace(SHA, NEW_SHA);

        // The second company has the lower ID and comes last in the file.
        assertThat(importing(first + second).added()).isEqualTo(2);
        assertThat(store.locked).containsExactly(SECOND_COMPANY, COMPANY);
    }

    @Test
    void aDatabaseErrorIsReportedForItsFileAndTheOthersAreRead() {
        store.failingPeriod = LocalDate.of(2025, 3, 31);
        put("a.csv", sheet("2025-03-31", values("revenue", "1000")));
        put("b.csv", sheet("2026-03-31", values("revenue", "1000")));

        SheetImportReport report = statements.importSheets();

        assertThat(report).isEqualTo(new SheetImportReport(1, 0, 0,
                List.of(new SheetImportReport.Rejected("a.csv", List.of("could not be stored")))));
    }

    @Test
    void theSameDigitsInAnotherUnitAreOtherValues() {
        importing(sheet("2026-03-31", values("revenue", "1000")));

        SheetImportReport report =
                importing(sheet("2026-03-31", values("revenue", "1000")).replace(",10000000,", ",100000,"));

        assertThat(report.added()).isEqualTo(1);
    }

    @Test
    void readersAsOfADateSeeOnlyWhatWasKnownThen() {
        importing(sheet("2025-03-31", values("revenue", "1000"), "2025-05-10"));
        importing(sheet("2025-03-31", restated(), "2026-05-20"));
        importing(sheet("2026-03-31", values("revenue", "1000"), ""));

        assertThat(annual(LocalDate.of(2025, 5, 9))).isEmpty();
        assertThat(annual(LocalDate.of(2025, 5, 10))).extracting(Statement::revision).containsExactly(1);
        assertThat(annual(LocalDate.of(2026, 5, 20))).extracting(Statement::revision).containsExactly(2);
        // Without a publication date it is known from the day it was recorded.
        assertThat(annual(TODAY.minusDays(1))).hasSize(1);
        assertThat(annual(TODAY)).extracting(Statement::periodEnd)
                .containsExactly(LocalDate.of(2025, 3, 31), LocalDate.of(2026, 3, 31));
        assertThat(statements.annual(COMPANY, com.financeengine.filings.api.Basis.STANDALONE, TODAY)).isEmpty();
    }

    @Test
    void thePublicationDateOfTheDocumentServesWhenTheSheetHasNone() {
        store.documents.set(0, new SourceDocument(DOCUMENT, COMPANY, LocalDate.of(2026, 5, 1), "x", DocumentKind.UNKNOWN));

        importing(sheet("2026-03-31", values("revenue", "1000")));

        assertThat(annual(TODAY)).extracting(Statement::knownFrom).containsExactly(LocalDate.of(2026, 5, 1));
    }

    @Test
    void aHeldRevisionNeverHidesTheAcceptedOne() {
        importing(sheet("2026-03-31", values("revenue", "1000")));

        SheetImportReport report = importing(sheet("2026-03-31", values("revenue", "999000")));

        assertThat(report).isEqualTo(new SheetImportReport(0, 0, 1, List.of()));
        assertThat(annual(TODAY)).extracting(Statement::revision).containsExactly(1);
        assertThat(statements.hasHeld(COMPANY)).isTrue();
        assertThat(statements.held(10)).singleElement().satisfies(held -> {
            assertThat(held.status()).isEqualTo(StatementStatus.HELD);
            assertThat(held.holdReasons())
                    .containsExactly("profit_before_tax does not follow from income and expenses");
        });
    }

    @Test
    void theScaleIsComparedWithTheYearBeforeWhateverTheOrderOfTheFile() {
        String later = sheet("2026-03-31", values("revenue", "1000")).replace(",10000000,", ",1000000000,");
        String earlier = sheet("2025-03-31", values("revenue", "1000"));

        SheetImportReport report = importing(later + earlier.substring(HEADER.length() + 1));

        assertThat(report).isEqualTo(new SheetImportReport(1, 0, 1, List.of()));
        assertThat(annual(TODAY)).extracting(Statement::periodEnd).containsExactly(LocalDate.of(2025, 3, 31));
    }

    @Test
    void theRequiredItemsFollowTheIndustry() {
        industry = Industry.BANK;

        importing(sheet("2026-03-31", values("revenue", "1000")));

        assertThat(statements.held(10)).singleElement()
                .satisfies(held -> assertThat(held.holdReasons()).containsExactly("advances is missing"));
    }

    @Test
    void theOwnerMayAcceptAHeldStatementWithANote() {
        UUID id = heldStatement();

        assertThatThrownBy(() -> statements.accept(id, " ")).isInstanceOf(InvalidStatementException.class);
        assertThatThrownBy(() -> statements.accept(id, "x".repeat(2001)))
                .isInstanceOf(InvalidStatementException.class);
        StatementRecord accepted = statements.accept(id, "  as printed  ");

        assertThat(accepted.status()).isEqualTo(StatementStatus.ACCEPTED);
        assertThat(accepted.decisionNote()).isEqualTo("as printed");
        assertThat(accepted.holdReasons()).isNotEmpty();
        assertThat(annual(TODAY)).extracting(Statement::acceptedByOwner).containsExactly(true);
        assertThat(statements.hasHeld(COMPANY)).isFalse();
        assertThatThrownBy(() -> statements.reject(id, null)).isInstanceOf(StatementConflictException.class);
    }

    @Test
    void theOwnerMayRejectAHeldStatementAndItIsNeverRead() {
        UUID id = heldStatement();

        assertThat(statements.reject(id, null).status()).isEqualTo(StatementStatus.REJECTED);
        assertThat(annual(TODAY)).isEmpty();
        assertThat(statements.hasHeld(COMPANY)).isFalse();
        assertThatThrownBy(() -> statements.accept(id, "late")).isInstanceOf(StatementConflictException.class);
    }

    @Test
    void unknownThingsAreNotFound() {
        assertThatThrownBy(() -> statements.accept(UUID.randomUUID(), "note"))
                .isInstanceOf(StatementNotFoundException.class);
        assertThatThrownBy(() -> statements.statements(UUID.randomUUID(), 10))
                .isInstanceOf(CompanyNotFoundException.class);
        assertThatThrownBy(() -> statements.held(0)).isInstanceOf(InvalidStatementException.class);
    }

    @Test
    void aFileWithAnyBadPartStoresNothingAndTheOthersAreStillRead() {
        String good = sheet("2025-03-31", values("revenue", "1000"));
        String unknownIsin = good + sheet("2026-03-31", values("revenue", "1000"))
                .substring(HEADER.length() + 1).replace(ISIN, "XX0000000009");
        String unknownDocument = good + sheet("2026-03-31", values("revenue", "1000"))
                .substring(HEADER.length() + 1).replace(SHA, "b".repeat(64));
        put("a.csv", unknownIsin);
        put("b.csv", unknownDocument);
        put("c.csv", good + "nonsense\n");
        put("d.txt", "not a sheet");

        SheetImportReport report = statements.importSheets();

        assertThat(report.added()).isZero();
        assertThat(report.rejected()).extracting(SheetImportReport.Rejected::file)
                .containsExactly("a.csv", "b.csv", "c.csv");
        assertThat(report.rejected().get(0).problems()).containsExactly("no company has the ISIN XX0000000009");
        assertThat(report.rejected().get(1).problems())
                .containsExactly("XX0000000001 2026-03-31: the company has no document with this SHA-256");
        assertThat(store.statements).isEmpty();

        put("e.CSV", good);
        assertThat(statements.importSheets().added()).isEqualTo(1);
    }

    @Test
    void anXbrlDocumentIsStoredWithTagsAndContexts() throws IOException {
        xbrl(MadeFiling.sound());

        List<StatementRecord> created = statements.readXbrl(DOCUMENT);

        assertThat(created).singleElement().satisfies(statement -> {
            assertThat(statement.status()).isEqualTo(StatementStatus.ACCEPTED);
            assertThat(statement.origin()).isEqualTo(StatementOrigin.XBRL);
            assertThat(statement.documentId()).isEqualTo(DOCUMENT);
            assertThat(statement.figures()).allSatisfy(figure -> {
                assertThat(figure.page()).isNull();
                assertThat(figure.tag()).isNotBlank();
                assertThat(figure.context()).isNotBlank();
            });
        });
        assertThat(statements.readXbrl(DOCUMENT)).isEmpty();
    }

    @Test
    void whatTheReaderCouldNotReadHoldsTheStatement() throws IOException {
        xbrl(MadeFiling.sound().replace(">2000000000<", ">about two hundred<"));

        assertThat(statements.readXbrl(DOCUMENT)).singleElement().satisfies(statement -> {
            assertThat(statement.status()).isEqualTo(StatementStatus.HELD);
            assertThat(statement.holdReasons()).contains("other_income is not a plain number");
        });
        assertThat(annual(TODAY)).isEmpty();
    }

    @Test
    void anXbrlFileOfAnotherCompanyIsHeld() throws IOException {
        xbrl(MadeFiling.sound().replace("INE000A01010", "INE999A01019"));

        assertThat(statements.readXbrl(DOCUMENT)).singleElement().satisfies(statement -> {
            assertThat(statement.status()).isEqualTo(StatementStatus.HELD);
            assertThat(statement.holdReasons()).containsExactly("the file is of another company's ISIN");
        });
    }

    @Test
    void anUnreadableXbrlFileStoresNothing() throws IOException {
        xbrl("not XML");

        assertThatThrownBy(() -> statements.readXbrl(DOCUMENT)).isInstanceOf(InvalidStatementException.class);
        assertThat(store.statements).isEmpty();
    }

    // A figure read from the file says where it is from, so it replaces the same one typed into a sheet.
    @Test
    void theSameFiguresReadFromXbrlReplaceThoseOfASheet() throws IOException {
        xbrl(MadeFiling.sound());
        StatementRecord read = statements.readXbrl(DOCUMENT).get(0);
        store.statements.set(0, new StatementRecord(read.id(), read.companyId(), read.periodEnd(), read.months(),
                read.basis(), read.revision(), read.audited(), read.currency(), read.unitScale(), read.documentId(),
                StatementOrigin.SHEET, read.publishedOn(), read.recordedAt(), read.status(), read.holdReasons(),
                read.decisionNote(), read.figures()));

        assertThat(statements.readXbrl(DOCUMENT)).singleElement().satisfies(statement -> {
            assertThat(statement.revision()).isEqualTo(2);
            assertThat(statement.origin()).isEqualTo(StatementOrigin.XBRL);
        });
        assertThat(statements.readXbrl(DOCUMENT)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {"MADEUP, ACCEPTED", "madeup, ACCEPTED", "OTHER, HELD", "none, HELD"})
    void anOlderFileWithoutAnIsinIsMatchedByTheSymbol(String companySymbol, StatementStatus status)
            throws IOException {
        symbol = companySymbol;
        xbrl(MadeFiling.sound()
                .replace("http://www.sebi.gov.in/xbrl/2025-01-31/in-capmkt",
                        "http://www.bseindia.com/xbrl/fin/2020-03-31/in-bse-fin")
                .replaceAll("<in-capmkt:ISIN [^\n]*", "<in-capmkt:Symbol contextRef=\"Year\">MADEUP</in-capmkt:Symbol>"));

        assertThat(statements.readXbrl(DOCUMENT)).singleElement().satisfies(statement -> {
            assertThat(statement.status()).isEqualTo(status);
            assertThat(statement.holdReasons()).isEqualTo(status == StatementStatus.ACCEPTED ? List.of()
                    : List.of("the file names no ISIN and its symbol is not the company's"));
        });
    }

    private void xbrl(String content) throws IOException {
        Files.writeString(stored, content);
    }

    private UUID heldStatement() {
        importing(sheet("2026-03-31", values("revenue", "999000")));
        return statements.held(1).get(0).id();
    }

    private List<Statement> annual(LocalDate asOf) {
        return statements.annual(COMPANY, com.financeengine.filings.api.Basis.CONSOLIDATED, asOf);
    }

    @Test
    void aSheetThatDisagreesWithWhatTheChecksAcceptedIsHeld() {
        UUID checked = UUID.randomUUID();
        store.statements.add(new StatementRecord(checked, COMPANY, LocalDate.of(2026, 3, 31), 12,
                com.financeengine.filings.api.Basis.CONSOLIDATED, 1, null, "INR", new BigDecimal("10000000"),
                DOCUMENT, StatementOrigin.PDF, null, NOW, StatementStatus.HELD, List.of(), null,
                List.of(new FigureRecord(com.financeengine.filings.api.Item.REVENUE, new BigDecimal("999"), 1,
                        null, null))));
        store.acceptByChecks(checked, "made up");

        SheetImportReport report = importing(sheet("2026-03-31", values("revenue", "1000")));

        assertThat(report.held()).isEqualTo(1);
        assertThat(store.statements.getLast().holdReasons())
                .containsExactly("differs from the statement the checks accepted");
        assertThat(annual(TODAY)).extracting(Statement::revision).containsExactly(1);
    }

    @Test
    void anImportHasTheHeldStatementsJudgedAgain() {
        Acceptance acceptance = mock(Acceptance.class);
        statements = new Statements(store, companiesOfTest, new Symbols(), new OneFile(), dataDir,
                TransactionOperations.withoutTransaction(), acceptance, Clock.fixed(NOW, ZoneOffset.UTC));

        importing(sheet("2026-03-31", values("revenue", "1000")));

        verify(acceptance).judge(COMPANY, ReportingKind.GENERAL);
    }

    private SheetImportReport importing(String sheet) {
        put("sheet.csv", sheet);
        return statements.importSheets();
    }

    private void put(String name, String content) {
        try {
            Files.writeString(dataDir.resolve("inbox").resolve(name), content, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> values(String item, String value) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("revenue", "1000");
        values.put("other_income", "100");
        values.put("total_expenses", "900");
        values.put("profit_before_tax", "200");
        values.put("tax", "50");
        values.put("profit_after_tax", "150");
        values.put("profit_owners", "150");
        values.put("finance_costs", "20");
        values.put("total_assets", "1000");
        values.put("equity", "600");
        values.put("total_liabilities", "400");
        values.put("borrowings_long", "100");
        values.put("borrowings_short", "50");
        values.put("cash", "0");
        values.put("eps_basic", "12.5");
        values.put(item, value);
        return values;
    }

    private static Map<String, String> restated() {
        Map<String, String> values = values("revenue", "1010");
        values.put("total_expenses", "910");
        return values;
    }

    private static String sheet(String periodEnd, Map<String, String> values) {
        return sheet(periodEnd, values, "");
    }

    private static String sheet(String periodEnd, Map<String, String> values, String publishedOn) {
        StringBuilder sheet = new StringBuilder(HEADER).append('\n');
        values.forEach((item, value) -> sheet.append(String.join(",", ISIN, periodEnd, "CONSOLIDATED", "true",
                "10000000", item, value, "7", SHA, publishedOn)).append('\n'));
        return sheet.toString();
    }

    /** Only the list is asked for. */
    private final class Symbols implements CompanyAdmin {

        @Override
        public List<CompanyRecord> companies(int limit) {
            return List.of(new CompanyRecord(COMPANY, "Made Up", industry, ListingStatus.LISTED, symbol, null,
                    List.of()));
        }

        @Override
        public CompanyRecord add(CompanyDraft company) {
            throw new UnsupportedOperationException();
        }

        @Override
        public CompanyRecord update(UUID id, CompanyDraft company) {
            throw new UnsupportedOperationException();
        }
    }

    /** Only the stored file is asked for. */
    private final class OneFile implements Documents {

        @Override
        public DocumentContent content(UUID id) {
            return new DocumentContent(stored, "results.xml");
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
