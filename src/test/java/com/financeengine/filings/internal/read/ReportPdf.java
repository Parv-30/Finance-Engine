package com.financeengine.filings.internal.read;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** A made-up report of two pages, in crore, whose sums all add up. */
final class ReportPdf {

    static final String COMPANY = "Acme Widgets Limited";
    private static final float SIZE = 10;

    private ReportPdf() {
    }

    static void save(Path file) throws IOException {
        save(file, false);
    }

    /** How a file is printed: the figures in crore or lakh, where the columns are, any stamp. */
    private record Print(int scale, String unit, float current, float previous, float shift, String stamp) {

        static final Print REPORT = new Print(1, "crore", 440, 540, 0, null);
    }

    /** The same report re-saved with a stamp and everything moved a little. */
    static void saveStampedCopy(Path file) throws IOException {
        save(file, false, new Print(1, "crore", 440, 540, 7, "Certified true copy"));
    }

    /** A filing of the same year, printed for itself: in lakhs and other columns. */
    static void saveResultsInLakhs(Path file) throws IOException {
        save(file, false, new Print(100, "lakhs", 400, 500, 0, null));
    }

    static void save(Path file, boolean encrypted) throws IOException {
        save(file, encrypted, Print.REPORT);
    }

    private static void save(Path file, boolean encrypted, Print print) throws IOException {
        try (PDDocument document = new PDDocument()) {
            page(document, print, "Standalone Balance Sheet as at 31 March 2025", new String[][] {
                {"ASSETS"},
                {"Non-current assets"},
                {"Property, plant and equipment", "500.00", "450.00"},
                {"Other non-current assets", "100.00", "90.00"},
                {"Total non-current assets", "600.00", "540.00"},
                {"Current assets"},
                {"Inventories", "200.00", "180.00"},
                {"Cash and cash equivalents", "100.00", "80.00"},
                {"Total current assets", "300.00", "260.00"},
                {"Total assets", "900.00", "800.00"},
                {"EQUITY AND LIABILITIES"},
                {"Equity"},
                {"Equity share capital", "100.00", "100.00"},
                {"Other equity", "400.00", "350.00"},
                {"Total equity", "500.00", "450.00"},
                {"Liabilities"},
                {"Non-current liabilities"},
                {"Borrowings", "150.00", "140.00"},
                {"Total non-current liabilities", "150.00", "140.00"},
                {"Current liabilities"},
                {"Borrowings", "50.00", "60.00"},
                {"Total outstanding dues of micro enterprises", "20.00", "20.00"},
                {"Total outstanding dues of other creditors", "180.00", "130.00"},
                {"Total current liabilities", "250.00", "210.00"},
                {"Total liabilities", "400.00", "350.00"},
                {"Total equity and liabilities", "900.00", "800.00"}});
            page(document, print, "Standalone Statement of Profit and Loss for the year ended 31 March 2025",
                    new String[][] {
                        {"Revenue from operations", "1,000.00", "900.00"},
                        {"Other income", "50.00", "40.00"},
                        {"Total income", "1,050.00", "940.00"},
                        {"Finance costs", "20.00", "18.00"},
                        {"Other expenses", "780.00", "712.00"},
                        {"Total expenses", "800.00", "730.00"},
                        {"Profit before tax", "250.00", "210.00"},
                        {"Total tax expense", "65.00", "48.00"},
                        {"Profit for the year", "185.00", "162.00"}});
            if (encrypted) {
                StandardProtectionPolicy policy =
                        new StandardProtectionPolicy("owner", "user", new AccessPermission());
                policy.setEncryptionKeyLength(128);
                document.protect(policy);
            }
            document.save(file.toFile());
        }
    }

    private static void page(PDDocument document, Print print, String title, String[][] rows) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            draw(content, font, 50 + print.shift(), 46, COMPANY);
            draw(content, font, 50 + print.shift(), 60, title);
            draw(content, font, 50 + print.shift(), 74, "(Rs. in " + print.unit() + ")");
            row(content, font, print, 92, new String[] {"Particulars", "31 March 2025", "31 March 2024"});
            for (int i = 0; i < rows.length; i++) {
                String[] cells = rows[i].clone();
                for (int column = 1; column < cells.length; column++) {
                    cells[column] = scaled(cells[column], print.scale());
                }
                row(content, font, print, 110 + i * 16, cells);
            }
            if (print.stamp() != null) {
                draw(content, font, 200, 800, print.stamp());
            }
        }
    }

    private static void row(PDPageContentStream content, PDFont font, Print print, float top, String[] cells)
            throws IOException {
        draw(content, font, 50 + print.shift(), top, cells[0]);
        if (cells.length > 1) {
            ending(content, font, print.current() + print.shift(), top, cells[1]);
            ending(content, font, print.previous() + print.shift(), top, cells[2]);
        }
    }

    private static void ending(PDPageContentStream content, PDFont font, float right, float top, String text)
            throws IOException {
        draw(content, font, right - font.getStringWidth(text) / 1000 * SIZE, top, text);
    }

    private static String scaled(String amount, int scale) {
        BigDecimal value = new BigDecimal(amount.replace(",", "")).multiply(BigDecimal.valueOf(scale));
        return new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(value);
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
