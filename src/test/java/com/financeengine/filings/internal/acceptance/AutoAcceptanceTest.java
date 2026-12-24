package com.financeengine.filings.internal.acceptance;

import static com.financeengine.filings.internal.statement.Item.BORROWINGS_LONG;
import static com.financeengine.filings.internal.statement.Item.BORROWINGS_SHORT;
import static com.financeengine.filings.internal.statement.Item.EQUITY;
import static com.financeengine.filings.internal.statement.Item.FINANCE_COSTS;
import static com.financeengine.filings.internal.statement.Item.OTHER_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.OTHER_INCOME;
import static com.financeengine.filings.internal.statement.Item.PROFIT_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_BEFORE_TAX;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static com.financeengine.filings.internal.statement.Item.TAX;
import static com.financeengine.filings.internal.statement.Item.TOTAL_ASSETS;
import static com.financeengine.filings.internal.statement.Item.TOTAL_EXPENSES;
import static com.financeengine.filings.internal.statement.Item.TOTAL_LIABILITIES;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.FigureRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.Item;
import com.financeengine.filings.internal.statement.MemoryStatementStore;
import com.financeengine.filings.internal.statement.PageMarks;
import com.financeengine.filings.internal.statement.PdfReading;
import com.financeengine.filings.internal.statement.PdfStatements;
import com.financeengine.filings.internal.statement.SourceDocument;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.filings.internal.statement.StatementsForTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Made-up figures. An annual report, a results filing of the same year and the year before. */
class AutoAcceptanceTest {

    private static final String VERSION = "2-made";
    private static final LocalDate END = LocalDate.of(2025, 3, 31);
    private static final UUID COMPANY = UUID.randomUUID();

    private final MemoryStatementStore store = new MemoryStatementStore();
    private final UUID annual = document("annual", DocumentKind.ANNUAL_REPORT);
    private final UUID results = document("results", DocumentKind.FINANCIAL_RESULTS);
    private final UUID filed = document("filed", DocumentKind.OTHER);
    private PdfStatements statements;
    private StatementReview review;

    // item, this year, the year before
    private static final Object[][] YEAR = {
        {REVENUE, "1000", "900"}, {OTHER_INCOME, "50", "40"}, {TOTAL_EXPENSES, "800", "730"},
        {FINANCE_COSTS, "20", "18"}, {PROFIT_BEFORE_TAX, "250", "210"}, {TAX, "65", "48"},
        {PROFIT_AFTER_TAX, "185", "162"}, {TOTAL_ASSETS, "900", "800"}, {EQUITY, "500", "450"},
        {TOTAL_LIABILITIES, "400", "350"}, {BORROWINGS_LONG, "150", "140"}, {BORROWINGS_SHORT, "50", "60"}};

    @BeforeEach
    void on() {
        use(service(VERSION));
    }

    @Test
    void allFiveConditionsAcceptItAsCheckedWithTheEvidence() {
        lastYearFiled();
        offer(results, report());

        offer(annual, report());

        assertThat(accepted()).singleElement().satisfies(statement -> {
            assertThat(store.acceptedByChecks(statement.id())).isTrue();
            assertThat(statement.decisionNote()).isNull();
            assertThat(store.evidence.get(statement.id())).contains(VERSION, "revenue: in a sum that holds",
                    "finance_costs: equals the reading", "borrowings_long previous year: agrees");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "2-other"})
    void nothingIsAcceptedUnlessTheSwitchNamesTheReaderVersion(String switched) {
        use(service(switched));
        lastYearFiled();
        offer(results, report());

        offer(annual, report());

        assertThat(accepted()).isEmpty();
        assertThat(held()).allSatisfy(statement -> assertThat(statement.holdReasons())
                .contains(PdfStatements.OWNER_DECIDES));
    }

    @Test
    void aProblemOfTheReaderHoldsIt() {
        lastYearFiled();
        offer(results, report());

        offer(annual, report().reason("revenue is on two lines"));

        assertHeld("the reader reported a problem");
    }

    @Test
    void aMissingRequiredItemHoldsIt() {
        lastYearFiled();
        offer(results, report().without(TAX));

        offer(annual, report().without(TAX));

        assertHeld("a statement check does not pass");
    }

    @Test
    void pagesGivenByTheOwnerHoldIt() {
        lastYearFiled();
        offer(results, report());

        offer(annual, report().givenPages());

        assertHeld("the pages were given, so their basis is not confirmed");
    }

    @Test
    void afterGivenPagesAReadWithFoundPagesIsANewRevision() {
        lastYearFiled();
        offer(results, report());
        offer(annual, report().givenPages());

        offer(annual, report());

        assertThat(accepted()).singleElement()
                .satisfies(statement -> assertThat(statement.documentId()).isEqualTo(annual));
    }

    @Test
    void figuresTheTwoReadingsDoNotShareHoldIt() {
        lastYearFiled();
        offer(results, report());

        offer(annual, report().disagreed(REVENUE));

        assertThat(accepted()).isEmpty();
        assertThat(heldOf(annual).holdReasons()).contains("the two readings did not agree on every figure");
    }

    @Test
    void withNothingForTheYearBeforeTheColumnIsNotAnchored() {
        offer(results, report().noPrevious());

        offer(annual, report());

        assertHeld("the previous year column of revenue is not confirmed");
    }

    @Test
    void aPreviousColumnThatDiffersHoldsIt() {
        lastYearFiled();
        offer(results, report());

        offer(annual, report().previous(BORROWINGS_LONG, "141"));

        assertHeld("borrowings_long: the previous year differs from another source");
    }

    @Test
    void theYearBeforeTypedFromTheSameFileAnchorsNothing() {
        lastYear(annual, StatementOrigin.SHEET, StatementStatus.ACCEPTED);
        offer(results, report().noPrevious());

        offer(annual, report());

        assertHeld("the previous year column of revenue is not confirmed");
    }

    @Test
    void aFigureInNoSumNeedsAnotherDocument() {
        lastYearFiled();

        offer(annual, report());

        assertHeld("finance_costs has no second witness");
    }

    @Test
    void asecondReadingOfTheSameFileIsNoWitness() {
        lastYearFiled();
        offer(annual, report().givenPages());

        offer(annual, report());

        assertThat(accepted()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = DocumentKind.class, names = {"ANNUAL_REPORT", "OTHER", "UNKNOWN"})
    void anotherCopyOfTheSameKindOfFileIsNoWitness(DocumentKind kind) {
        lastYearFiled();
        offer(document("copy", kind), report());

        offer(annual, report());

        assertThat(accepted()).isEmpty();
    }

    @Test
    void theNextYearsPreviousColumnIsAWitnessAndTheHeldStatementIsJudgedAgain() {
        lastYearFiled();
        offer(annual, report());
        assertThat(accepted()).isEmpty();

        offer(document("next", DocumentKind.ANNUAL_REPORT), nextYear());

        assertThat(accepted()).singleElement()
                .satisfies(statement -> assertThat(statement.periodEnd()).isEqualTo(END));
    }

    @Test
    void anotherReadingThatDisagreesHoldsIt() {
        lastYearFiled();
        offer(results, report());
        offer(document("next", DocumentKind.ANNUAL_REPORT), nextYear().previous(REVENUE, "1001"));

        offer(annual, report());

        assertThat(accepted()).isEmpty();
    }

    @Test
    void aHeldXbrlStatementThatDisagreesHoldsIt() {
        lastYearFiled();
        statement(filed, END, StatementOrigin.XBRL, StatementStatus.HELD,
                List.of(figure(REVENUE, "1001")));
        offer(results, report());

        offer(annual, report());

        assertThat(accepted()).isEmpty();
    }

    @Test
    void aTermSmallerThanTheRoundingOfItsSumIsNotWitnessedByIt() {
        lastYearFiled();
        offer(results, report());

        offer(annual, report().with(OTHER_AFTER_TAX, "1", "1"));

        assertThat(accepted()).noneMatch(statement -> statement.documentId().equals(annual));
        assertThat(heldOf(annual).holdReasons()).contains("other_after_tax has no second witness");
    }

    @Test
    void anAcceptedYearIsNeverAcceptedAgain() {
        lastYearFiled();
        offer(results, report());
        offer(annual, report());
        List<StatementRecord> first = accepted();

        offer(results, report().with(REVENUE, "1001", "900").reason("changed"));

        assertThat(accepted()).isEqualTo(first);
    }

    @Test
    void whatTheOwnerRejectsIsNotAcceptedAgain() {
        lastYearFiled();
        offer(results, report());
        offer(annual, report());
        UUID id = accepted().getFirst().id();

        review.reject(id, "wrong");
        offer(document("second results", DocumentKind.FINANCIAL_RESULTS), report());

        assertThat(store.statement(id).orElseThrow().status()).isEqualTo(StatementStatus.REJECTED);
        assertThat(accepted()).isEmpty();
    }

    @Test
    void aCopyUnderAnotherKindIsNoWitnessOfItself() {
        lastYearFiled();
        offer(results, report().printed(marks("revenue|1000|900", "tax|65|48")));

        offer(annual, report().printed(marks("revenue|1000|900", "tax|65|48")));

        assertThat(accepted()).isEmpty();
    }

    @Test
    void aStampedCopyWithMostOfTheSameLinesIsNoWitness() {
        lastYearFiled();
        offer(results, report().printed(marks("revenue|1000|900", "tax|65|48", "certified true copy|1|2")));

        offer(annual, report().printed(marks("revenue|1000|900", "tax|65|48")));

        assertThat(accepted()).isEmpty();
    }

    @Test
    void aReadingWithNothingToTellItsPagesByIsNoWitness() {
        lastYearFiled();
        offer(results, report().printed(List.of()));

        offer(annual, report());

        assertThat(accepted()).isEmpty();
    }

    @Test
    void aStatementReadBeforeReadingsWereKeptStaysHeldAndBlocksNothing() {
        lastYearFiled();
        offer(annual, report());
        store.readings.clear();

        offer(results, report());

        assertThat(heldOf(annual).status()).isEqualTo(StatementStatus.HELD);
        assertThat(accepted()).isEmpty();
    }

    @Test
    void aFileWithARejectedStatementIsNoWitness() {
        lastYearFiled();
        statement(results, END.minusYears(3), StatementOrigin.SHEET, StatementStatus.REJECTED, List.of());
        offer(results, report());

        offer(annual, report());

        assertThat(accepted()).noneMatch(one -> one.documentId().equals(annual));
    }

    @Test
    void aFileWithARejectedStatementAnchorsNothing() {
        lastYearFiled();
        statement(filed, END.minusYears(3), StatementOrigin.SHEET, StatementStatus.REJECTED, List.of());
        offer(results, report().noPrevious());

        offer(annual, report());

        assertHeld("the previous year column of revenue is not confirmed");
    }

    @Test
    void aSumThatIsOneUnitOutWitnessesNothing() {
        lastYearFiled();
        offer(results, report().only(FINANCE_COSTS));

        offer(annual, report().with(PROFIT_AFTER_TAX, "186", "162"));

        assertThat(accepted()).noneMatch(one -> one.documentId().equals(annual));
        assertThat(heldOf(annual).holdReasons()).contains("profit_after_tax has no second witness");
    }

    @Test
    void anInsurerIsNeverAccepted() {
        use(service(VERSION, Industry.INSURER));
        lastYearFiled();
        offer(results, report());

        offer(annual, report());

        assertThat(accepted()).isEmpty();
    }

    private void use(StatementsForTest.Service service) {
        statements = service.pdf();
        review = service.review();
    }

    private StatementsForTest.Service service(String switched) {
        return service(switched, Industry.GENERAL);
    }

    private StatementsForTest.Service service(String switched, Industry industry) {
        Company company = new Company(COMPANY, "Acme", industry, ListingStatus.LISTED, List.of());
        Companies companies = new Companies() {
            @Override
            public List<Company> all() {
                return List.of(company);
            }

            @Override
            public Optional<Company> company(UUID id) {
                return Optional.of(company);
            }
        };
        return StatementsForTest.of(store, companies, new AutoAcceptance(store, switched));
    }

    private UUID document(String content, DocumentKind kind) {
        UUID id = UUID.randomUUID();
        store.addDocument(new SourceDocument(id, COMPANY, null, content, kind), content);
        return id;
    }

    private void offer(UUID document, Made made) {
        UUID read = UUID.randomUUID();
        store.readerVersions.put(read, VERSION);
        List<PdfReading.Figure> figures = made.figures.values().stream().toList();
        statements.offer(new PdfReading(read, document, made.end, Basis.STANDALONE, VERSION, BigDecimal.ONE,
                figures, made.reasons, made.found,
                made.pages != null ? made.pages : marks("line of " + document)));
    }

    private static List<PageMarks> marks(String... lines) {
        return List.of(new PageMarks(1, Set.of(lines), Set.of()));
    }

    private static Made report() {
        Made made = new Made(END);
        for (Object[] row : YEAR) {
            made.with((Item) row[0], (String) row[1], (String) row[2]);
        }
        return made;
    }

    // Its previous column is this year's figures.
    private static Made nextYear() {
        Made made = new Made(END.plusYears(1));
        for (Object[] row : YEAR) {
            made.with((Item) row[0], (String) row[1], (String) row[1]);
        }
        return made;
    }

    private void lastYearFiled() {
        lastYear(filed, StatementOrigin.XBRL, StatementStatus.ACCEPTED);
    }

    private void lastYear(UUID document, StatementOrigin origin, StatementStatus status) {
        List<FigureRecord> figures = new ArrayList<>();
        for (Object[] row : YEAR) {
            figures.add(figure((Item) row[0], (String) row[2]));
        }
        statement(document, END.minusYears(1), origin, status, figures);
    }

    private void statement(UUID document, LocalDate end, StatementOrigin origin, StatementStatus status,
            List<FigureRecord> figures) {
        store.statements.add(new StatementRecord(UUID.randomUUID(), COMPANY, end, 12,
                com.financeengine.filings.api.Basis.STANDALONE, 1, true, "INR", BigDecimal.ONE, document, origin,
                null, java.time.Instant.EPOCH, status, List.of(), null, figures));
    }

    private static FigureRecord figure(Item item, String value) {
        return new FigureRecord(com.financeengine.filings.api.Item.valueOf(item.name()), new BigDecimal(value), 1,
                null, null);
    }

    private List<StatementRecord> accepted() {
        return store.statements.stream()
                .filter(one -> one.origin() == StatementOrigin.PDF && one.status() == StatementStatus.ACCEPTED)
                .toList();
    }

    private List<StatementRecord> held() {
        return store.statements.stream().filter(one -> one.status() == StatementStatus.HELD).toList();
    }

    private StatementRecord heldOf(UUID document) {
        return held().stream().filter(one -> one.documentId().equals(document)).toList().getLast();
    }

    private void assertHeld(String reason) {
        assertThat(accepted()).isEmpty();
        assertThat(heldOf(annual).holdReasons()).contains(reason);
    }

    private static final class Made {

        private final LocalDate end;
        private final Map<Item, PdfReading.Figure> figures = new EnumMap<>(Item.class);
        private final List<String> reasons = new ArrayList<>();
        private boolean found = true;
        private List<PageMarks> pages;

        private Made(LocalDate end) {
            this.end = end;
        }

        // The borrowings are inside a balance sheet section sum, as the reader would find.
        Made with(Item item, String value, String previous) {
            figures.put(item, new PdfReading.Figure(item, new BigDecimal(value),
                    previous == null ? null : new BigDecimal(previous), 1, true,
                    item == BORROWINGS_LONG || item == BORROWINGS_SHORT));
            return this;
        }

        Made previous(Item item, String previous) {
            return with(item, figures.get(item).value().toPlainString(), previous);
        }

        Made noPrevious() {
            List.copyOf(figures.keySet()).forEach(item -> previous(item, null));
            return this;
        }

        Made disagreed(Item item) {
            PdfReading.Figure one = figures.get(item);
            figures.put(item, new PdfReading.Figure(item, one.value(), one.previous(), 1, false, one.summed()));
            reasons.add(item.code() + ": the two readings differ");
            return this;
        }

        Made without(Item item) {
            figures.remove(item);
            return this;
        }

        Made reason(String reason) {
            reasons.add(reason);
            return this;
        }

        Made printed(List<PageMarks> marks) {
            pages = marks;
            return this;
        }

        Made only(Item item) {
            figures.keySet().retainAll(Set.of(item));
            return this;
        }

        Made givenPages() {
            found = false;
            return this;
        }
    }
}
