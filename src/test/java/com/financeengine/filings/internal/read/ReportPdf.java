package com.financeengine.filings.internal.read;

import java.io.IOException;
import java.nio.file.Path;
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

    static void save(Path file, boolean encrypted) throws IOException {
        try (PDDocument document = new PDDocument()) {
            page(document, "Standalone Balance Sheet as at 31 March 2025", new String[][] {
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
            page(document, "Standalone Statement of Profit and Loss for the year ended 31 March 2025",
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

    private static void page(PDDocument document, String title, String[][] rows) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        try (PDPageContentStream content = new PDPageContentStream(document, page)) {
            draw(content, font, 50, 46, COMPANY);
            draw(content, font, 50, 60, title);
            draw(content, font, 50, 74, "(Rs. in crore)");
            row(content, font, 92, new String[] {"Particulars", "31 March 2025", "31 March 2024"});
            for (int i = 0; i < rows.length; i++) {
                row(content, font, 110 + i * 16, rows[i]);
            }
        }
    }

    private static void row(PDPageContentStream content, PDFont font, float top, String[] cells)
            throws IOException {
        draw(content, font, 50, top, cells[0]);
        if (cells.length > 1) {
            draw(content, font, 440 - font.getStringWidth(cells[1]) / 1000 * SIZE, top, cells[1]);
            draw(content, font, 540 - font.getStringWidth(cells[2]) / 1000 * SIZE, top, cells[2]);
        }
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
