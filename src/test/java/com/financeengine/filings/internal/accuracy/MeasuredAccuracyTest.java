package com.financeengine.filings.internal.accuracy;

import static com.financeengine.filings.internal.statement.Item.BORROWINGS_LONG;
import static com.financeengine.filings.internal.statement.Item.BORROWINGS_SHORT;
import static com.financeengine.filings.internal.statement.Item.CASH;
import static com.financeengine.filings.internal.statement.Item.EQUITY;
import static com.financeengine.filings.internal.statement.Item.FINANCE_COSTS;
import static com.financeengine.filings.internal.statement.Item.OTHER_INCOME;
import static com.financeengine.filings.internal.statement.Item.PROFIT_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_BEFORE_TAX;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static com.financeengine.filings.internal.statement.Item.TAX;
import static com.financeengine.filings.internal.statement.Item.TOTAL_ASSETS;
import static com.financeengine.filings.internal.statement.Item.TOTAL_EXPENSES;
import static com.financeengine.filings.internal.statement.Item.TOTAL_LIABILITIES;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.financeengine.filings.api.AcceptedBy;
import com.financeengine.filings.api.AccuracyReport;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.FigureRecord;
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
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.MemoryStatementStore;
import com.financeengine.filings.internal.statement.PageMarks;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.ReadEvidence;
import com.financeengine.filings.internal.statement.SourceDocument;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Made-up figures, worked by hand. XBRL is in rupees, the reports in crore. */
class MeasuredAccuracyTest {

    private static final String VERSION = "2-made";
    private static final LocalDate END = LocalDate.of(2025, 3, 31);
    private static final BigDecimal CRORE = new BigDecimal("10000000");

    private final List<Company> companies = new ArrayList<>();
    /** Newest first. */
    private final List<ReadRecord> reads = new ArrayList<>();
    private final MemoryStatementStore store = new MemoryStatementStore() {
        @Override
        public List<ReadEvidence> readings(UUID companyId) {
            return super.readings(companyId).stream()
                    .filter(one -> document(one.reading().documentId()).orElseThrow().companyId().equals(companyId))
                    .toList();
        }
    };

    // item, this year, the year before
    private static final Object[][] YEAR = {
        {REVENUE, "1000", "900"}, {OTHER_INCOME, "50", "40"}, {TOTAL_EXPENSES, "800", "730"},
        {FINANCE_COSTS, "20", "18"}, {PROFIT_BEFORE_TAX, "250", "210"}, {TAX, "65", "48"},
        {PROFIT_AFTER_TAX, "185", "162"}, {TOTAL_ASSETS, "900", "800"}, {EQUITY, "500", "450"},
        {TOTAL_LIABILITIES, "400", "350"}, {BORROWINGS_LONG, "150", "140"}, {BORROWINGS_SHORT, "50", "60"}};

    @Test
    void theWorkedCaseCountsWrongAcceptedCoverageAndReading() {
        UUID first = company("First");
        UUID second = company("Second");
        // Twelve XBRL figures each: cash is never read, short borrowings are not in XBRL.
        xbrl(first, END, StatementStatus.ACCEPTED);
        xbrl(second, END, StatementStatus.ACCEPTED);
        lastYearFiled(first);
        // Both filings of the first print the same wrong finance costs, so the checks take it.
        read(first, "results", DocumentKind.FINANCIAL_RESULTS, year().with(FINANCE_COSTS, "21"));
        read(first, "annual", DocumentKind.ANNUAL_REPORT, year().with(FINANCE_COSTS, "21"));
        // The second has nothing to confirm it, so its wrong revenue is held.
        read(second, "alone", DocumentKind.ANNUAL_REPORT, year().with(REVENUE, "1001"));

        AccuracyReport report = report("");

        assertThat(report.filesNotRead()).isZero();
        AccuracyReport.Version version = report.versions().getFirst();
        assertThat(version.readerVersion()).isEqualTo(VERSION);
        assertThat(version.statements()).isEqualTo(2);
        assertThat(version.statementsAccepted()).isEqualTo(1);
        assertThat(version.figures()).isEqualTo(24);
        assertThat(version.figuresAccepted()).isEqualTo(11);
        assertThat(version.uncheckedAccepted()).isEqualTo(1);
        assertThat(version.reading()).isEqualTo(new AccuracyReport.Counts(30, 3, 3));
        assertThat(version.companies()).extracting(AccuracyReport.OfCompany::name, AccuracyReport.OfCompany::reading)
                .containsExactly(tuple("First", new AccuracyReport.Counts(20, 2, 2)),
                        tuple("Second", new AccuracyReport.Counts(10, 1, 1)));
        assertThat(version.items())
                .contains(new AccuracyReport.OfItem(api(FINANCE_COSTS), new AccuracyReport.Counts(1, 2, 0)),
                        new AccuracyReport.OfItem(api(CASH), new AccuracyReport.Counts(0, 0, 3)));
        assertThat(version.wrongAccepted()).singleElement().satisfies(wrong -> {
            assertThat(wrong.company()).isEqualTo("First");
            assertThat(wrong.item()).isEqualTo(api(FINANCE_COSTS));
            assertThat(wrong.read()).isEqualByComparingTo("21");
            assertThat(wrong.readUnitScale()).isEqualByComparingTo(CRORE);
            assertThat(wrong.xbrl()).isEqualByComparingTo("200000000");
            assertThat(wrong.byChecks()).isFalse();
        });
    }

    @ParameterizedTest
    @CsvSource({"XBRL, 0", "SHEET, 1"})
    void xbrlIsNeverEvidenceForTheYearBefore(StatementOrigin origin, int accepted) {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        // Only the year before as accepted can anchor the column: the results filing prints none.
        lastYear(company, origin);
        Report noPrevious = year();
        noPrevious.figures.values().forEach(both -> both[1] = null);
        read(company, "results", DocumentKind.FINANCIAL_RESULTS, noPrevious);
        read(company, "annual", DocumentKind.ANNUAL_REPORT, year());

        assertThat(report("").versions().getFirst().statementsAccepted()).isEqualTo(accepted);
    }

    @Test
    void whatTheChecksDidAcceptCountsEvenAfterItWasRejected() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        ReadRecord read = read(company, "alone", DocumentKind.ANNUAL_REPORT, year().with(REVENUE, "1001"));
        StatementRecord taken = statement(company, END, read.documentId(), StatementOrigin.PDF,
                StatementStatus.REJECTED, CRORE, List.of(), AcceptedBy.CHECKS);
        store.insert(taken, read.id());
        reads.set(0, of(read.id(), read.documentId(), ReadStatus.HELD, VERSION, taken.id()));

        AccuracyReport.Version version = report("").versions().getFirst();

        assertThat(version.statementsAccepted()).isEqualTo(1);
        assertThat(version.wrongAccepted()).singleElement()
                .satisfies(wrong -> assertThat(wrong.byChecks()).isTrue());
    }

    @Test
    void onlyAnAcceptedXbrlStatementIsAnAnswerKey() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.HELD);
        read(company, "alone", DocumentKind.ANNUAL_REPORT, year());

        assertThat(report("").versions()).isEmpty();
    }

    @Test
    void aReadThatFoundNothingIsAllMissingAlsoWhereItHasNoVersion() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        UUID empty = document(company, "empty", DocumentKind.ANNUAL_REPORT);
        reads.addFirst(of(UUID.randomUUID(), empty, ReadStatus.NOTHING, VERSION, null));
        UUID refused = document(company, "refused", DocumentKind.ANNUAL_REPORT);
        reads.addFirst(of(UUID.randomUUID(), refused, ReadStatus.FAILED, null, null));

        AccuracyReport report = report("");

        assertThat(report.filesNotRead()).isEqualTo(1);
        assertThat(report.versions().getFirst().reading()).isEqualTo(new AccuracyReport.Counts(0, 0, 24));
        assertThat(report.versions().getFirst().statements()).isEqualTo(1);
    }

    @Test
    void aCompanyWhoseOnlyFileWasNeverReadCountsAsMissingInEveryTable() {
        UUID first = company("First");
        UUID second = company("Second");
        xbrl(first, END, StatementStatus.ACCEPTED);
        xbrl(second, END, StatementStatus.ACCEPTED);
        UUID refused = document(first, "refused", DocumentKind.ANNUAL_REPORT);
        reads.addFirst(of(UUID.randomUUID(), refused, ReadStatus.FAILED, null, null));
        read(second, "alone", DocumentKind.ANNUAL_REPORT, year());

        AccuracyReport.Version version = report("").versions().getFirst();

        assertThat(version.filesNotRead()).isEqualTo(1);
        assertThat(version.reading()).isEqualTo(new AccuracyReport.Counts(11, 0, 13));
        assertThat(version.companies()).extracting(AccuracyReport.OfCompany::name, AccuracyReport.OfCompany::reading)
                .containsExactly(tuple("First", new AccuracyReport.Counts(0, 0, 12)),
                        tuple("Second", new AccuracyReport.Counts(11, 0, 1)));
        assertThat(version.items())
                .contains(new AccuracyReport.OfItem(api(REVENUE), new AccuracyReport.Counts(1, 0, 1)));
        // Coverage stays a matter of what this version did read.
        assertThat(version.statements()).isEqualTo(1);
        assertThat(version.figures()).isEqualTo(12);
    }

    @Test
    void theNewestReadOfAFileIsCountedOnceAndVersionsAreKeptApart() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        UUID file = document(company, "annual", DocumentKind.ANNUAL_REPORT);
        read(file, "1-old", year().with(REVENUE, "5"));
        read(file, VERSION, year().with(REVENUE, "5"));
        read(file, VERSION, year());

        AccuracyReport report = report("");

        assertThat(report.currentVersion()).isEqualTo(VERSION);
        assertThat(report.versions()).extracting(AccuracyReport.Version::readerVersion)
                .containsExactly(VERSION, "1-old");
        assertThat(report.versions().getFirst().reading()).isEqualTo(new AccuracyReport.Counts(11, 0, 1));
        assertThat(report.versions().getLast().reading()).isEqualTo(new AccuracyReport.Counts(10, 1, 1));
    }

    @Test
    void aLaterReportThatDisagreesDoesNotHideWhatTheOthersWouldHaveAccepted() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        lastYearFiled(company);
        read(company, "results", DocumentKind.FINANCIAL_RESULTS, year().with(FINANCE_COSTS, "21"));
        read(company, "annual", DocumentKind.ANNUAL_REPORT, year().with(FINANCE_COSTS, "21"));
        // Next year's report prints the right figure for this year: seen alone, it would bar both.
        Report next = year();
        next.figures.replaceAll((item, both) -> new String[] {both[0], both[0]});
        read(document(company, "next", DocumentKind.ANNUAL_REPORT), END.plusYears(1), VERSION, next);

        AccuracyReport.Version version = report("").versions().getFirst();

        assertThat(version.statementsAccepted()).isZero();
        assertThat(version.figuresJudged()).isEqualTo(11);
        assertThat(version.wrongAccepted()).extracting(AccuracyReport.WrongFigure::item)
                .containsExactly(api(FINANCE_COSTS));
    }

    @Test
    void whatOnlyAnotherYearsXbrlWouldLetThroughIsStillCountedWrong() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        lastYear(company, StatementOrigin.XBRL);
        Report noPrevious = year().with(FINANCE_COSTS, "21");
        noPrevious.figures.values().forEach(both -> both[1] = null);
        read(company, "results", DocumentKind.FINANCIAL_RESULTS, noPrevious);
        read(company, "annual", DocumentKind.ANNUAL_REPORT, year().with(FINANCE_COSTS, "21"));

        AccuracyReport.Version version = report("").versions().getFirst();

        // Coverage is still without XBRL; only the count of wrong figures takes its help.
        assertThat(version.statementsAccepted()).isZero();
        assertThat(version.figuresAccepted()).isZero();
        assertThat(version.wrongAccepted()).extracting(AccuracyReport.WrongFigure::item)
                .containsExactly(api(FINANCE_COSTS));
    }

    @Test
    void eachVersionSaysHowManyFilesItHasNotRead() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        read(document(company, "annual", DocumentKind.ANNUAL_REPORT), "1-old", year());
        UUID results = document(company, "results", DocumentKind.FINANCIAL_RESULTS);
        read(results, "1-old", year());
        read(results, VERSION, year());

        AccuracyReport report = report("");

        assertThat(report.filesNotRead()).isZero();
        assertThat(report.versions()).extracting(AccuracyReport.Version::readerVersion,
                        AccuracyReport.Version::filesNotRead)
                .containsExactly(tuple(VERSION, 1), tuple("1-old", 0));
        assertThat(report.versions()).extracting(AccuracyReport.Version::reading)
                .containsExactly(new AccuracyReport.Counts(11, 0, 13), new AccuracyReport.Counts(22, 0, 2));
    }

    @ParameterizedTest
    @ValueSource(strings = {"the file is of another company's ISIN",
        "the file names no ISIN and its symbol is not the company's"})
    void xbrlOfAnotherCompanyIsNoAnswerKeyEvenWhereItDiffers(String mismatch) {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.HELD, mismatch, "differs from the statement the checks accepted");
        read(company, "alone", DocumentKind.ANNUAL_REPORT, year());

        assertThat(report("").yearsHeldXbrl()).isEqualTo(1);
        assertThat(report("").versions()).isEmpty();
    }

    @Test
    void aYearWhoseXbrlIsHeldForAnotherReasonIsLeftOutAndSaidSo() {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.HELD, "total_assets is missing");
        xbrl(company, END.minusYears(1), StatementStatus.REJECTED);

        assertThat(report("").yearsHeldXbrl()).isEqualTo(1);
        assertThat(report("").versions()).isEmpty();
    }

    // Each of these bars the checks as things stand; a report arriving before it would not have been barred.
    @ParameterizedTest
    @CsvSource({"ACCEPTED, 17", "REJECTED, 18"})
    void aStatementOfAnotherYearDoesNotHideWhatWouldHaveBeenAccepted(StatementStatus status, String financeCosts) {
        UUID company = company("First");
        xbrl(company, END, StatementStatus.ACCEPTED);
        lastYearFiled(company);
        // Disagreeing with the previous year column, or rejecting the file that confirms it.
        UUID filed = reads.getFirst().documentId();
        List<FigureRecord> figures = List.of(new FigureRecord(api(FINANCE_COSTS), new BigDecimal(financeCosts), 1,
                null, null));
        store.insert(statement(company, END.minusYears(1),
                status == StatementStatus.REJECTED ? filed : document(company, "typed", DocumentKind.OTHER),
                StatementOrigin.SHEET, status, CRORE, figures, null), null);
        Report noPrevious = year().with(FINANCE_COSTS, "21");
        noPrevious.figures.values().forEach(both -> both[1] = null);
        read(company, "results", DocumentKind.FINANCIAL_RESULTS, noPrevious);
        read(company, "annual", DocumentKind.ANNUAL_REPORT, year().with(FINANCE_COSTS, "21"));

        AccuracyReport.Version version = report("").versions().getFirst();

        assertThat(version.statementsAccepted()).isZero();
        assertThat(version.wrongAccepted()).extracting(AccuracyReport.WrongFigure::item)
                .containsExactly(api(FINANCE_COSTS));
    }

    @Test
    void theSwitchIsOnlyShown() {
        assertThat(report("2-other").switchedOnVersion()).isEqualTo("2-other");
    }

    private AccuracyReport report(String switchedOn) {
        Companies all = new Companies() {
            @Override
            public List<Company> all() {
                return companies;
            }

            @Override
            public Optional<Company> company(UUID id) {
                return companies.stream().filter(one -> one.id().equals(id)).findFirst();
            }
        };
        Reads stored = new Reads() {
            @Override
            public ReadStarted start(UUID documentId, LocalDate periodEnd, Basis basis, ReadPages pages) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<ReadRecord> reads(int limit) {
                return reads;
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
        };
        return new MeasuredAccuracy(all, stored, store, VERSION, switchedOn).report();
    }

    private UUID company(String name) {
        UUID id = UUID.randomUUID();
        companies.add(new Company(id, name, Industry.GENERAL, ListingStatus.LISTED, List.of()));
        return id;
    }

    private UUID document(UUID company, String content, DocumentKind kind) {
        UUID id = UUID.randomUUID();
        String sha256 = company + content;
        store.addDocument(new SourceDocument(id, company, null, sha256, kind), sha256);
        return id;
    }

    private void xbrl(UUID company, LocalDate end, StatementStatus status, String... reasons) {
        List<FigureRecord> figures = new ArrayList<>();
        year().with(CASH, "70").without(BORROWINGS_SHORT).figures.forEach((item, both) -> figures.add(
                new FigureRecord(api(item), new BigDecimal(both[0]).multiply(CRORE), null, "tag", "context")));
        store.insert(new StatementRecord(UUID.randomUUID(), company, end, 12, Basis.STANDALONE, 1, null, "INR",
                BigDecimal.ONE, UUID.randomUUID(), StatementOrigin.XBRL, null, Instant.EPOCH, status,
                List.of(reasons), null, figures), null);
    }

    private void lastYear(UUID company, StatementOrigin origin) {
        List<FigureRecord> figures = new ArrayList<>();
        year().figures.forEach((item, both) -> figures.add(
                new FigureRecord(api(item), new BigDecimal(both[1]), 1, null, null)));
        store.insert(statement(company, END.minusYears(1), document(company, "typed", DocumentKind.OTHER), origin,
                StatementStatus.ACCEPTED, CRORE, figures, null), null);
    }

    private static StatementRecord statement(UUID company, LocalDate end, UUID document, StatementOrigin origin,
            StatementStatus status, BigDecimal scale, List<FigureRecord> figures, AcceptedBy by) {
        return new StatementRecord(UUID.randomUUID(), company, end, 12, Basis.STANDALONE, 1, null, "INR", scale,
                document, origin, null, Instant.EPOCH, status, List.of(), null, figures, by, List.of());
    }

    private void lastYearFiled(UUID company) {
        Report before = new Report();
        year().figures.forEach((item, both) -> before.figures.put(item, new String[] {both[1], "1"}));
        read(document(company, "filed", DocumentKind.OTHER), END.minusYears(1), VERSION, before);
    }

    private ReadRecord read(UUID company, String content, DocumentKind kind, Report report) {
        return read(document(company, content, kind), END, VERSION, report);
    }

    private ReadRecord read(UUID document, String version, Report report) {
        return read(document, END, version, report);
    }

    private ReadRecord read(UUID document, LocalDate end, String version, Report report) {
        UUID id = UUID.randomUUID();
        List<PdfReading.Figure> figures = new ArrayList<>();
        report.figures.forEach((item, both) -> figures.add(new PdfReading.Figure(item, new BigDecimal(both[0]),
                both[1] == null ? null : new BigDecimal(both[1]), 4, true, false)));
        store.saveReading(new PdfReading(id, document, end,
                com.financeengine.filings.internal.statement.Basis.STANDALONE, version, CRORE, figures, List.of(), true,
                List.of(new PageMarks(4, Set.of(document + " line"), Set.of(document + " figure")))));
        ReadRecord read = new ReadRecord(id, document, end, Basis.STANDALONE, null, ReadStatus.HELD, List.of(),
                version, null, Instant.EPOCH, null);
        reads.addFirst(read);
        return read;
    }

    private static ReadRecord of(UUID id, UUID document, ReadStatus status, String version, UUID statement) {
        return new ReadRecord(id, document, END, Basis.STANDALONE, null, status, List.of(), version, null,
                Instant.EPOCH, statement);
    }

    private static com.financeengine.filings.api.Item api(Item item) {
        return com.financeengine.filings.api.Item.valueOf(item.name());
    }

    private static Report year() {
        Report report = new Report();
        for (Object[] row : YEAR) {
            report.figures.put((Item) row[0], new String[] {(String) row[1], (String) row[2]});
        }
        return report;
    }

    private static final class Report {

        private final Map<Item, String[]> figures = new EnumMap<>(Item.class);

        Report with(Item item, String value) {
            figures.put(item, new String[] {value, "1"});
            if (item == REVENUE) {
                figures.get(item)[1] = "900";
            } else if (item == FINANCE_COSTS) {
                figures.get(item)[1] = "18";
            }
            return this;
        }

        Report without(Item item) {
            figures.remove(item);
            return this;
        }
    }
}
