package com.financeengine.filings.internal.notes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** A made-up report: one list of lines for each page. */
final class NotesPdf {

    private NotesPdf() {
    }

    static void encrypt(Path source, Path target) {
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner", "user", new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
            document.save(target.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** One page of two columns side by side, the left one drawn first, as a report's are. */
    static Path saveColumns(Path file, List<String> left, List<String> right) {
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                column(content, font, 50, left);
                column(content, font, 320, right);
            }
            document.save(file.toFile());
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void column(PDPageContentStream content, PDType1Font font, float across, List<String> lines)
            throws IOException {
        float top = 700;
        for (String line : lines) {
            content.beginText();
            content.setFont(font, 10);
            content.newLineAtOffset(across, top);
            content.showText(line);
            content.endText();
            top -= 14;
        }
    }

    /** A line of one page, drawn in the order given wherever it stands. */
    record Line(float across, float up, boolean bold, String text) {
    }

    static Line line(int up, String text) {
        return new Line(50, up, false, text);
    }

    static Line heading(int up, String text) {
        return new Line(50, up, true, text);
    }

    static Path savePlaced(Path file, Line... lines) {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                for (Line line : lines) {
                    content.beginText();
                    content.setFont(new PDType1Font(line.bold() ? Standard14Fonts.FontName.HELVETICA_BOLD
                            : Standard14Fonts.FontName.HELVETICA), 10);
                    content.newLineAtOffset(line.across(), line.up());
                    content.showText(line.text());
                    content.endText();
                }
            }
            document.save(file.toFile());
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @SafeVarargs
    static Path save(Path file, List<String>... pages) {
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (List<String> lines : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    float top = 700;
                    for (String line : lines) {
                        content.beginText();
                        content.setFont(font, 10);
                        content.newLineAtOffset(50, top);
                        content.showText(line);
                        content.endText();
                        top -= 14;
                    }
                }
            }
            document.save(file.toFile());
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
