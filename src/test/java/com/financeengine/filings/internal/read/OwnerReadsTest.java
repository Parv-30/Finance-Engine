package com.financeengine.filings.internal.read;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Basis;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.DocumentContent;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentNotFoundException;
import com.financeengine.filings.api.DocumentRecord;
import com.financeengine.filings.api.DocumentSource;
import com.financeengine.filings.api.DocumentStatus;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.InvalidReadException;
import com.financeengine.filings.api.Item;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.PageNotFoundException;
import com.financeengine.filings.api.ReadConflictException;
import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadNotFoundException;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadSection;
import com.financeengine.filings.api.ReadStatus;
import com.financeengine.filings.api.StatementOrigin;
import com.financeengine.filings.api.StatementRecord;
import com.financeengine.filings.api.StatementStatus;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.statement.SheetFigure;
import com.financeengine.filings.internal.statement.PdfStatements;
import com.financeengine.filings.internal.statement.SheetStatement;
import com.financeengine.filings.internal.statement.StatementStore;
import com.financeengine.filings.internal.statement.StatementSheet;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionOperations;

/** The sheet of a reading and the picture of a page, without a database. Made-up values. */
class OwnerReadsTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String SHA = "b".repeat(64);
    private static final Instant AT = Instant.parse("2025-05-02T03:04:05Z");

    private final ReadStore store = mock(ReadStore.class);
    private final DocumentStore documentStore = mock(DocumentStore.class);
    private final Documents documents = mock(Documents.class);
    private final Companies companies = mock(Companies.class);
    private final StatementStore statements = mock(StatementStore.class);
    private final OwnerReads reads = new OwnerReads(store, documentStore, documents, companies,
            mock(WorkflowLauncher.class), mock(EngineRuns.class), statements, TransactionOperations.withoutTransaction(),
            Clock.fixed(AT, ZoneOffset.UTC));

    @TempDir
    private Path directory;

    private void read(ReadStatus status, ReadLine... lines) {
        read(status, List.of(), List.of(PdfStatements.OWNER_DECIDES), lines);
    }

    private void read(ReadStatus status, List<String> problems, List<String> holdReasons, ReadLine... lines) {
        UUID statement = status == ReadStatus.HELD ? ID : null;
        when(store.read(ID)).thenReturn(Optional.of(new ReadRecord(ID, ID, LocalDate.of(2025, 3, 31),
                Basis.CONSOLIDATED, null, status, problems, "1", ID, AT, statement)));
        when(statements.statement(ID)).thenReturn(Optional.of(new StatementRecord(ID, ID, LocalDate.of(2025, 3, 31),
                12, Basis.CONSOLIDATED, 1, null, "INR", BigDecimal.ONE, ID, StatementOrigin.PDF, null, AT,
                StatementStatus.HELD, holdReasons, null, List.of())));
        when(store.lines(ID)).thenReturn(List.of(lines));
        when(documentStore.document(ID)).thenReturn(Optional.of(document(DocumentStatus.STORED)));
        when(companies.company(ID)).thenReturn(Optional.of(new Company(ID, "Acme Widgets Limited",
                Industry.GENERAL, ListingStatus.LISTED, List.of("XX0000000001", "XX0000000019"))));
    }

    private static DocumentRecord document(DocumentStatus status) {
        return new DocumentRecord(ID, ID, SHA, DocumentSource.INBOX, null, "report.pdf", DocumentKind.ANNUAL_REPORT,
                status, null, AT, AT, null);
    }

    private static ReadLine line(Item item, int page, String value, String unitScale, String problem) {
        return new ReadLine(item, ReadSection.BALANCE_SHEET, page, "=printed, \"text\"", "1", "2",
                value == null ? null : new BigDecimal(value), unitScale == null ? null : new BigDecimal(unitScale),
                problem);
    }

    @Test
    void theSheetOfAReadingIsOneTheImportTakes() throws IOException {
        read(ReadStatus.HELD, List.of("revenue: the two readings differ"),
                List.of(PdfStatements.OWNER_DECIDES, "total_assets is missing"),
                line(Item.EPS_BASIC, 3, "4.50", "1", null),
                line(Item.EQUITY, 2, "1200.00", "10000000", null),
                line(Item.EQUITY, 2, "1200.00", "10000000", null),
                line(Item.CASH, 2, "-5.25", "10000000", null),
                line(Item.REVENUE, 3, "9.00", "10000000", "the two readings differ"),
                line(null, 2, null, null, null));

        String sheet = reads.sheet(ID);
        List<SheetStatement> read = StatementSheet.read(
                new ByteArrayInputStream(sheet.getBytes(StandardCharsets.UTF_8)));

        assertThat(read).containsExactly(new SheetStatement("XX0000000019", LocalDate.of(2025, 3, 31),
                com.financeengine.filings.internal.statement.Basis.CONSOLIDATED, null, new BigDecimal("10000000"),
                SHA, null, java.util.Map.of(
                        internal("EPS_BASIC"), new SheetFigure(new BigDecimal("4.50"), 3),
                        internal("EQUITY"), new SheetFigure(new BigDecimal("1200.00"), 2),
                        internal("CASH"), new SheetFigure(new BigDecimal("-5.25"), 2))));
        // Nothing of the file's own text goes into a spreadsheet, and a doubtful figure is left to be typed.
        assertThat(sheet).doesNotContain("printed", "revenue");
    }

    private static com.financeengine.filings.internal.statement.Item internal(String name) {
        return com.financeengine.filings.internal.statement.Item.valueOf(name);
    }

    @Test
    void thereIsNoSheetOfAReadThatIsNotThereOrHasNoFigure() {
        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadNotFoundException.class);

        read(ReadStatus.HELD, line(null, 2, null, null, null));
        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadConflictException.class);
    }

    private ReadLine[] equityAndCash() {
        return new ReadLine[] {line(Item.EQUITY, 2, "1200", "10000000", null),
            line(Item.CASH, 2, "5", "10000000", null)};
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "the second reading failed: no one unit is named for every statement",
        "page 2: the lines above do not add to \"Total assets 5 4\"",
        "eps_basic times the shares is not within 10% of the profit",
        "no profit and loss page was found or given",
        "something not heard of before"
    })
    void aProblemThatIsNotAboutSingleFiguresRefusesTheSheet(String problem) {
        read(ReadStatus.HELD, List.of(problem), List.of(PdfStatements.OWNER_DECIDES), equityAndCash());

        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadConflictException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "total_assets is not equity, minority interest and liabilities",
        "profit_before_tax does not follow from income and expenses",
        "profit_after_tax does not follow from profit before tax",
        "cash is more than 50 times apart from the year before"
    })
    void aCheckThatFailsRefusesTheSheet(String reason) {
        read(ReadStatus.HELD, List.of(), List.of(reason, PdfStatements.OWNER_DECIDES), equityAndCash());

        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadConflictException.class);
    }

    @Test
    void aFigureWhosePreviousYearDiffersIsLeftOut() {
        read(ReadStatus.HELD, List.of(),
                List.of("equity: the previous year column differs from the accepted figures"), equityAndCash());

        assertThat(reads.sheet(ID)).contains(",cash,").doesNotContain(",equity,");
    }

    @Test
    void conditionsOfAutomaticAcceptanceThatSayNothingOfAValueDoNotBlockTheSheet() {
        read(ReadStatus.HELD, List.of(), List.of("the pages were given, so their basis is not confirmed",
                "the previous year column of equity is not confirmed", "cash has no second witness",
                "a statement of this year is already accepted"), equityAndCash());

        assertThat(reads.sheet(ID)).contains(",cash,", ",equity,");
    }

    // Only a held reading has been through every check.
    @ParameterizedTest
    @EnumSource(value = ReadStatus.class, mode = EnumSource.Mode.EXCLUDE, names = "HELD")
    void onlyAHeldReadingHasASheet(ReadStatus status) {
        read(status, equityAndCash());

        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadConflictException.class);
    }

    private static StatementRecord ofYear(LocalDate periodEnd, Basis basis, StatementStatus status) {
        return new StatementRecord(UUID.randomUUID(), ID, periodEnd, 12, basis, 1, null, "INR", BigDecimal.ONE, ID,
                StatementOrigin.PDF, null, AT, status, List.of(), null, List.of());
    }

    // Also the read's own statement, which is one of its year.
    @Test
    void thereIsNoSheetOnceTheOwnerHasRejectedAStatementOfThatYear() {
        read(ReadStatus.HELD, equityAndCash());
        when(statements.statements(ID)).thenReturn(List.of(
                ofYear(LocalDate.of(2025, 3, 31), Basis.CONSOLIDATED, StatementStatus.REJECTED)));

        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadConflictException.class);
    }

    @Test
    void aRejectionOfAnotherYearOrBasisDoesNotBlockTheSheet() {
        read(ReadStatus.HELD, equityAndCash());
        when(statements.statements(ID)).thenReturn(List.of(
                ofYear(LocalDate.of(2024, 3, 31), Basis.CONSOLIDATED, StatementStatus.REJECTED),
                ofYear(LocalDate.of(2025, 3, 31), Basis.STANDALONE, StatementStatus.REJECTED),
                ofYear(LocalDate.of(2025, 3, 31), Basis.CONSOLIDATED, StatementStatus.HELD)));

        assertThat(reads.sheet(ID)).contains(",cash,", ",equity,");
    }

    @Test
    void aHoldReasonOfAnEarlierRejectionRefusesTheSheet() {
        read(ReadStatus.HELD, List.of(), List.of("the owner has rejected a statement of this year"),
                equityAndCash());

        assertThatThrownBy(() -> reads.sheet(ID)).isInstanceOf(ReadConflictException.class);
    }

    private void stored(Path file) {
        when(documentStore.document(ID)).thenReturn(Optional.of(document(DocumentStatus.STORED)));
        when(documents.content(ID)).thenReturn(new DocumentContent(file, "report.pdf"));
    }

    @Test
    void aPageOfAStoredPdfIsDrawn() throws IOException {
        Path pdf = directory.resolve("made.pdf");
        ReportPdf.save(pdf);
        stored(pdf);

        assertThat(reads.pageImage(ID, 2)).startsWith(0x89, 'P', 'N', 'G');
        assertThatThrownBy(() -> reads.pageImage(ID, 3)).isInstanceOf(PageNotFoundException.class);
        assertThatThrownBy(() -> reads.pageImage(ID, 0)).isInstanceOf(InvalidReadException.class);
        assertThatThrownBy(() -> reads.pageImage(ID, 1001)).isInstanceOf(InvalidReadException.class);
    }

    @Test
    void onlyAStoredPdfThatCanBeReadIsDrawn() throws IOException {
        assertThatThrownBy(() -> reads.pageImage(ID, 1)).isInstanceOf(DocumentNotFoundException.class);

        when(documentStore.document(ID)).thenReturn(Optional.of(document(DocumentStatus.LISTED)));
        assertThatThrownBy(() -> reads.pageImage(ID, 1)).isInstanceOf(ReadConflictException.class);

        stored(Files.writeString(directory.resolve("other"), "not a PDF"));
        assertThatThrownBy(() -> reads.pageImage(ID, 1)).isInstanceOf(ReadConflictException.class);

        Path locked = directory.resolve("locked.pdf");
        ReportPdf.save(locked, true);
        stored(locked);
        assertThatThrownBy(() -> reads.pageImage(ID, 1)).isInstanceOf(ReadConflictException.class)
                .hasMessage("The PDF was refused: encrypted");
    }
}
