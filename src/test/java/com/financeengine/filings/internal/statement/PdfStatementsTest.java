package com.financeengine.filings.internal.statement;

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
import com.financeengine.filings.internal.acceptance.AutoAcceptance;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionOperations;

/** A statement read from a PDF: always held, and only compared where XBRL or a sheet is accepted. */
class PdfStatementsTest {

    private static final LocalDate END = LocalDate.of(2025, 3, 31);
    private static final UUID COMPANY = UUID.randomUUID();
    private static final UUID DOCUMENT = UUID.randomUUID();
    private static final BigDecimal CRORE = new BigDecimal("10000000");

    private final MemoryStatementStore store = new MemoryStatementStore();
    private Statements statements;

    @BeforeEach
    void setUp() {
        Company company = new Company(COMPANY, "Acme", Industry.GENERAL, ListingStatus.LISTED, List.of());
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
        store.addDocument(new SourceDocument(DOCUMENT, COMPANY, null, "a", DocumentKind.ANNUAL_REPORT), "a");
        statements = new Statements(store, companies, null, null, Path.of("unused"),
                TransactionOperations.withoutTransaction(), new AutoAcceptance(store, ""),
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void aPdfStatementIsHeldWithItsPagesAndTheReadersReasons() {
        PdfOutcome outcome = statements.offer(reading("1", List.of("revenue: the two readings differ"),
                figure(Item.REVENUE, "1000.00", "900.00")));

        assertThat(outcome.kind()).isEqualTo(PdfOutcome.Kind.HELD);
        assertThat(store.statements).singleElement().satisfies(statement -> {
            assertThat(statement.status()).isEqualTo(StatementStatus.HELD);
            assertThat(statement.origin()).isEqualTo(StatementOrigin.PDF);
            assertThat(statement.holdReasons()).contains("revenue: the two readings differ",
                    "total_assets is missing", PdfStatements.OWNER_DECIDES);
            assertThat(statement.figures()).containsExactly(
                    new FigureRecord(com.financeengine.filings.api.Item.REVENUE, new BigDecimal("1000.00"), 4,
                            null, null));
        });
    }

    @Test
    void theSameReadingAgainAddsNothingButANewReaderVersionDoes() {
        statements.offer(reading("1", List.of(), figure(Item.REVENUE, "1000.00", null)));

        assertThat(statements.offer(reading("1", List.of(), figure(Item.REVENUE, "1000", null))).kind())
                .isEqualTo(PdfOutcome.Kind.UNCHANGED);
        assertThat(store.statements).hasSize(1);
        assertThat(statements.offer(reading("2", List.of(), figure(Item.REVENUE, "1000.00", null))).kind())
                .isEqualTo(PdfOutcome.Kind.HELD);
        assertThat(store.statements).extracting(StatementRecord::revision).containsExactly(1, 2);
    }

    @Test
    void anAcceptedSheetWinsAndThePdfIsOnlyComparedWithIt() {
        accepted(StatementOrigin.SHEET, END, "10000000000", "500000000");
        List<StatementRecord> before = new ArrayList<>(store.statements);

        PdfOutcome outcome = statements.offer(reading("1", List.of(),
                figure(Item.REVENUE, "1000.00", null), figure(Item.OTHER_INCOME, "51.00", null)));

        assertThat(outcome.kind()).isEqualTo(PdfOutcome.Kind.COMPARED);
        assertThat(outcome.notes()).containsExactly("other_income differs from the accepted figures");
        assertThat(store.statements).isEqualTo(before);
    }

    @Test
    void aPreviousYearColumnThatDisagreesWithTheAcceptedYearIsAReason() {
        accepted(StatementOrigin.XBRL, END.minusYears(1), "9000000000", "400000000");

        statements.offer(reading("1", List.of(),
                figure(Item.REVENUE, "1000.00", "900.00"), figure(Item.OTHER_INCOME, "50.00", "41.00")));

        assertThat(store.statements.getLast().holdReasons())
                .contains("other_income: the previous year column differs from the accepted figures")
                .noneMatch(reason -> reason.startsWith("revenue:"));
    }

    private void accepted(StatementOrigin origin, LocalDate end, String revenue, String otherIncome) {
        store.statements.add(new StatementRecord(UUID.randomUUID(), COMPANY, end, 12,
                com.financeengine.filings.api.Basis.STANDALONE, 1, true, "INR", BigDecimal.ONE, DOCUMENT, origin,
                null, Instant.EPOCH, StatementStatus.ACCEPTED, List.of(), null,
                List.of(stored(com.financeengine.filings.api.Item.REVENUE, revenue),
                        stored(com.financeengine.filings.api.Item.OTHER_INCOME, otherIncome))));
    }

    private static FigureRecord stored(com.financeengine.filings.api.Item item, String value) {
        return new FigureRecord(item, new BigDecimal(value), 1, null, null);
    }

    private static PdfReading.Figure figure(Item item, String value, String previous) {
        return new PdfReading.Figure(item, new BigDecimal(value),
                previous == null ? null : new BigDecimal(previous), 4, true, false);
    }

    private PdfReading reading(String version, List<String> reasons, PdfReading.Figure... figures) {
        UUID read = UUID.randomUUID();
        store.readerVersions.put(read, version);
        return new PdfReading(read, DOCUMENT, END, Basis.STANDALONE, version, CRORE,
                List.of(figures), reasons, true, List.of());
    }
}
