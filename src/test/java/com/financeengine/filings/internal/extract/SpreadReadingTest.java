package com.financeengine.filings.internal.extract;

import static com.financeengine.filings.internal.pdf.StatementPart.BALANCE_SHEET;
import static com.financeengine.filings.internal.pdf.StatementPart.PROFIT_AND_LOSS;
import static com.financeengine.filings.internal.statement.Item.EPS_BASIC;
import static com.financeengine.filings.internal.statement.Item.EQUITY;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static com.financeengine.filings.internal.statement.Item.TOTAL_ASSETS;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.internal.pdf.PdfDocument;
import com.financeengine.filings.internal.pdf.PdfLimits;
import com.financeengine.filings.internal.pdf.StatementPageFinder;
import com.financeengine.filings.internal.pdf.PageRules;
import com.financeengine.filings.internal.pdf.StatementPart;
import com.financeengine.filings.internal.statement.Basis;
import com.financeengine.filings.internal.statement.ReportingKind;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A statement printed as two columns side by side on one wide page. */
class SpreadReadingTest {

    private static final float SIZE = 10;
    private static final PDRectangle SPREAD = new PDRectangle(1190, 842);
    private static final float RIGHT = 600;
    private static final String COMPANY = "Acme Widgets Limited";
    private static final String UNIT = "(C in crore)";

    @TempDir
    Path directory;

    @Test
    void readsBothColumnsOfEachStatement() throws IOException {
        Reading reading = read(save(balanceSheet("31st March, 2024"), this::profitAndLoss));

        assertThat(reading.problems()).isEmpty();
        assertThat(reading.figures().get(TOTAL_ASSETS).value()).isEqualByComparingTo("1500");
        assertThat(reading.figures().get(EQUITY).value()).isEqualByComparingTo("900");
        assertThat(reading.figures().get(EQUITY).previous()).isEqualByComparingTo("800");
        assertThat(reading.figures().get(REVENUE).value()).isEqualByComparingTo("1000");
        assertThat(reading.figures().get(EPS_BASIC).value()).isEqualByComparingTo("26.06");
        assertThat(reading.figures().get(EPS_BASIC).previous()).isEqualByComparingTo("31.07");
        assertThat(reading.agreed()).containsExactlyInAnyOrderElementsOf(reading.figures().keySet());
    }

    @Test
    void readsNothingWhenTheColumnsAreNotForTheSameYears() throws IOException {
        Reading reading = read(save(balanceSheet("31st March, 2023"), this::profitAndLoss));

        assertThat(reading.figures()).isEmpty();
    }

    @Test
    void findsTheSpreadPagesByTheirHeadings() throws IOException {
        Path file = save(balanceSheet("31st March, 2024"), this::profitAndLoss);

        try (PdfDocument pdf = PdfDocument.open(file, PdfLimits.DEFAULTS, Clock.systemUTC())) {
            StatementPageFinder finder = new StatementPageFinder(PageRules.DEFAULTS);
            assertThat(finder.find(pdf, BALANCE_SHEET, Basis.STANDALONE, COMPANY)).containsExactly(1);
            assertThat(finder.find(pdf, PROFIT_AND_LOSS, Basis.STANDALONE, COMPANY)).containsExactly(2);
        }
    }

    private Reading read(Path file) {
        try (PdfDocument pdf = PdfDocument.open(file, PdfLimits.DEFAULTS, Clock.systemUTC())) {
            List<PageText> pages = List.of(page(pdf, 1, BALANCE_SHEET), page(pdf, 2, PROFIT_AND_LOSS));
            return new StatementReader(ReaderRules.load())
                    .read(ReportingKind.GENERAL, LocalDate.of(2025, 3, 31), COMPANY, pages);
        }
    }

    private static PageText page(PdfDocument pdf, int number, StatementPart part) {
        return new PageText(number, part, pdf.words(number), pdf.linesInFileOrder(number));
    }

    /** @param rightPrevious the earlier year as the right column heads it */
    private Consumer<PDPageContentStream> balanceSheet(String rightPrevious) {
        return content -> {
            head(content, "Standalone Balance Sheet", "As at 31st March, 2025");
            row(content, 0, 100, "Particulars", "31st March, 2025", "31st March, 2024");
            row(content, 0, 120, "Assets", "", "");
            row(content, 0, 134, "Property, Plant and Equipment", "300.00", "250.00");
            row(content, 0, 148, "Intangible Assets", "200.00", "200.00");
            row(content, 0, 162, "Inventories", "200.00", "200.00");
            row(content, 0, 176, "Cash and Cash Equivalents", "800.00", "750.00");
            row(content, 0, 190, "Total Assets", "1,500.00", "1,400.00");
            row(content, RIGHT, 100, "Particulars", "31st March, 2025", rightPrevious);
            row(content, RIGHT, 120, "Equity and Liabilities", "", "");
            row(content, RIGHT, 134, "Equity Share capital", "100.00", "100.00");
            row(content, RIGHT, 148, "Other Equity", "800.00", "700.00");
            row(content, RIGHT, 162, "Trade Payables", "600.00", "600.00");
            row(content, RIGHT, 176, "Total Equity and Liabilities", "1,500.00", "1,400.00");
        };
    }

    private void profitAndLoss(PDPageContentStream content) {
        head(content, "Standalone Statement of Profit and Loss", "For the year ended 31st March, 2025");
        row(content, 0, 100, "Particulars", "2024-25", "2023-24");
        row(content, 0, 120, "Revenue from operations", "1,000.00", "900.00");
        row(content, 0, 134, "Other income", "150.00", "140.00");
        row(content, 0, 148, "Total expenses", "800.00", "730.00");
        row(content, 0, 162, "Profit before tax", "350.00", "310.00");
        row(content, 0, 176, "Tax expense", "50.00", "40.00");
        row(content, 0, 190, "Profit for the year", "300.00", "270.00");
        row(content, RIGHT, 100, "Particulars", "2024-25", "2023-24");
        row(content, RIGHT, 120, "Earnings per Equity Share", "", "");
        row(content, RIGHT, 134, "Basic (in C)", "26.06", "31.07");
        row(content, RIGHT, 148, "Diluted (in C)", "26.06", "31.07");
    }

    private void head(PDPageContentStream content, String title, String period) {
        draw(content, 50, 30, "STANDALONE FINANCIAL STATEMENTS");
        draw(content, 50, 46, title);
        draw(content, 50, 60, period);
        draw(content, 470, 76, UNIT);
        draw(content, RIGHT + 470, 76, UNIT);
        draw(content, 50, 800, "110 " + COMPANY);
        draw(content, 950, 800, "Integrated Annual Report 2024-25 111");
    }

    @SafeVarargs
    private Path save(Consumer<PDPageContentStream>... pages) throws IOException {
        Path file = directory.resolve("report.pdf");
        try (PDDocument document = new PDDocument()) {
            for (Consumer<PDPageContentStream> drawn : pages) {
                PDPage page = new PDPage(SPREAD);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawn.accept(content);
                }
            }
            document.save(file.toFile());
        }
        return file;
    }

    private static void row(PDPageContentStream content, float left, float top, String label, String current,
            String previous) {
        draw(content, left + 50, top, label);
        endingAt(content, left + 440, top, current);
        endingAt(content, left + 540, top, previous);
    }

    private static void endingAt(PDPageContentStream content, float right, float top, String text) {
        try {
            draw(content, right - font().getStringWidth(text) / 1000 * SIZE, top, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void draw(PDPageContentStream content, float x, float top, String text) {
        try {
            content.beginText();
            content.setFont(font(), SIZE);
            content.newLineAtOffset(x, SPREAD.getHeight() - top);
            content.showText(text);
            content.endText();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PDFont font() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }
}
