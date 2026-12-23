package com.financeengine.filings.internal.pdf;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.zip.Deflater;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.util.Matrix;

/** Made-up PDFs. Positions are in points from the left and from the top of the page. */
final class MadePdf implements AutoCloseable {

    private static final float SIZE = 10;

    private final PDDocument document = new PDDocument();
    private final PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private PDPage page;

    MadePdf page() {
        return page(PDRectangle.A4);
    }

    MadePdf page(PDRectangle size) {
        page = new PDPage(size);
        document.addPage(page);
        return this;
    }

    MadePdf text(float x, float top, String text) {
        return draw(Matrix.getTranslateInstance(x, page.getMediaBox().getHeight() - top), text);
    }

    MadePdf textEndingAt(float right, float top, String text) {
        try {
            return text(right - font.getStringWidth(text) / 1000 * SIZE, top, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    MadePdf sideways(float x, float top, String text) {
        return draw(Matrix.getRotateInstance(Math.PI / 2, x, page.getMediaBox().getHeight() - top), text);
    }

    /** Lines of text down the left of the page. */
    MadePdf lines(float firstTop, String... lines) {
        for (int i = 0; i < lines.length; i++) {
            text(50, firstTop + i * 14, lines[i]);
        }
        return this;
    }

    /** Rows of a label and two right-aligned figures. */
    MadePdf figures(float firstTop, int rows) {
        for (int i = 0; i < rows; i++) {
            float top = firstTop + i * 14;
            text(50, top, "Item " + (char) ('A' + i % 26));
            textEndingAt(400, top, "1,23,456.00");
            textEndingAt(500, top, "(789.00)");
        }
        return this;
    }

    /**
     * Replaces the page's instructions with a Flate stream whose header says it has a preset
     * dictionary. PDFBox skips the header and unpacks it all the same.
     */
    MadePdf dictionaryHeaderContent(String instructions) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
        deflater.setInput(instructions.getBytes(StandardCharsets.US_ASCII));
        deflater.finish();
        byte[] packed = new byte[instructions.length() + 64];
        int length = deflater.deflate(packed);
        deflater.end();
        COSStream stream = document.getDocument().createCOSStream();
        try (OutputStream raw = stream.createRawOutputStream()) {
            raw.write(new byte[] {0x78, (byte) 0xBB});
            raw.write(packed, 0, length);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        stream.setItem(COSName.FILTER, COSName.FLATE_DECODE);
        page.getCOSObject().setItem(COSName.CONTENTS, stream);
        return this;
    }

    MadePdf picture() {
        try (PDPageContentStream content = append()) {
            BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_BYTE_GRAY);
            content.drawImage(LosslessFactory.createFromImage(document, image), 50, 50, 200, 200);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    MadePdf encrypt(String ownerPassword, String userPassword) {
        try {
            StandardProtectionPolicy policy =
                    new StandardProtectionPolicy(ownerPassword, userPassword, new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    Path save(Path directory, String name) {
        Path file = directory.resolve(name);
        try {
            document.save(file.toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file;
    }

    @Override
    public void close() throws IOException {
        document.close();
    }

    private MadePdf draw(Matrix matrix, String text) {
        try (PDPageContentStream content = append()) {
            content.beginText();
            content.setFont(font, SIZE);
            content.setTextMatrix(matrix);
            content.showText(text);
            content.endText();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return this;
    }

    private PDPageContentStream append() throws IOException {
        return new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true);
    }
}
