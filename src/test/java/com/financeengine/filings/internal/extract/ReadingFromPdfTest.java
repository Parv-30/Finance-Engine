package com.financeengine.filings.internal.extract;

import static com.financeengine.filings.internal.pdf.StatementPart.PROFIT_AND_LOSS;
import static com.financeengine.filings.internal.statement.Item.PROFIT_BEFORE_TAX;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.filings.internal.pdf.PdfDocument;
import com.financeengine.filings.internal.pdf.PdfLimits;
import com.financeengine.filings.internal.statement.ReportingKind;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The two readings on the text PDFBox itself gives, not on hand-made words. */
class ReadingFromPdfTest {

    private static final float SIZE = 10;

    @TempDir
    Path directory;

    @Test
    void bothReadingsAgreeOnAMadePdf() throws IOException {
        Path file = directory.resolve("report.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                row(content, 46, "Acme Widgets Limited", "", "");
                row(content, 60, "Statement of Profit and Loss (Rs. in crore)", "", "");
                row(content, 90, "Particulars", "31 March 2025", "31 March 2024");
                row(content, 110, "Revenue from operations", "1,000.00", "900.00");
                row(content, 124, "Other income", "150.00", "140.00");
                row(content, 138, "Total expenses", "800.00", "730.00");
                row(content, 152, "Profit before tax", "350.00", "(310.00)");
            }
            document.save(file.toFile());
        }
        try (PdfDocument pdf = PdfDocument.open(file, PdfLimits.DEFAULTS, Clock.systemUTC())) {
            PageText page = new PageText(1, PROFIT_AND_LOSS, pdf.words(1), pdf.linesInFileOrder(1));

            Reading reading = new StatementReader(ReaderRules.load())
                    .read(ReportingKind.GENERAL, LocalDate.of(2025, 3, 31), "Acme Widgets Ltd.", List.of(page));

            assertThat(reading.problems()).isEmpty();
            assertThat(reading.figures().get(REVENUE).value()).isEqualByComparingTo("1000");
            assertThat(reading.figures().get(PROFIT_BEFORE_TAX).previous()).isEqualByComparingTo("-310");
            assertThat(reading.agreed()).containsExactlyInAnyOrderElementsOf(reading.figures().keySet());
        }
    }

    private static void row(PDPageContentStream content, float top, String label, String current,
            String previous) throws IOException {
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        draw(content, font, 50, top, label);
        draw(content, font, 440 - width(font, current), top, current);
        draw(content, font, 540 - width(font, previous), top, previous);
    }

    private static float width(PDFont font, String text) throws IOException {
        return font.getStringWidth(text) / 1000 * SIZE;
    }

    private static void draw(PDPageContentStream content, PDFont font, float x, float top, String text)
            throws IOException {
        content.beginText();
        content.setFont(font, SIZE);
        content.newLineAtOffset(x, PDRectangle.A4.getHeight() - top);
        content.showText(text);
        content.endText();
    }
}
