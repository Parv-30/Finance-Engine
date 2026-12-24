package com.financeengine.filings.internal.pdf;

import static com.financeengine.filings.internal.pdf.PdfRefusedException.Reason.ENCRYPTED;
import static com.financeengine.filings.internal.pdf.PdfRefusedException.Reason.TOO_COMPLEX;
import static com.financeengine.filings.internal.pdf.PdfRefusedException.Reason.TOO_LARGE;
import static com.financeengine.filings.internal.pdf.PdfRefusedException.Reason.TOO_MANY_PAGES;
import static com.financeengine.filings.internal.pdf.PdfRefusedException.Reason.UNREADABLE;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.PageDrawer;
import org.apache.pdfbox.rendering.PageDrawerParameters;

/**
 * An open PDF, read one page at a time with disk scratch space. Pages are numbered from 1. A
 * scanned page simply has no words. Every method may throw {@link PdfRefusedException}. For one
 * thread.
 */
public final class PdfDocument implements AutoCloseable {

    private static final float IMAGE_DPI = 120;
    // A very narrow page keeps within the pixel limit and can still be far too long to show.
    private static final int MAX_IMAGE_SIDE = 4_000;

    private interface Work<T> {
        T run() throws IOException;
    }

    private final PDDocument document;
    private final PdfLimits limits;
    private final Deadline deadline;

    private PdfDocument(PDDocument document, PdfLimits limits, Deadline deadline) {
        this.document = document;
        this.limits = limits;
        this.deadline = deadline;
    }

    public static PdfDocument open(Path file, PdfLimits limits, Clock clock) {
        Deadline deadline = new Deadline(clock, limits.timeout());
        PDDocument document = guarded(() -> load(file, limits));
        PdfDocument opened = new PdfDocument(document, limits, deadline);
        try {
            opened.checkAccepted();
        } catch (PdfRefusedException refused) {
            opened.close();
            throw refused;
        }
        return opened;
    }

    public int pageCount() {
        return document.getNumberOfPages();
    }

    /** The words of a page with their positions, top to bottom. */
    public List<TextPiece> words(int page) {
        return read(page, () -> {
            WordStripper stripper = stripper(true);
            stripper.lines(document, page);
            return stripper.words();
        });
    }

    /** The lines of a page, arranged by position. */
    public List<String> lines(int page) {
        return read(page, () -> stripper(true).lines(document, page));
    }

    /** The lines of a page in the order the file draws them, for an independent second reading. */
    public List<String> linesInFileOrder(int page) {
        return read(page, () -> stripper(false).lines(document, page));
    }

    /** As {@link #linesInFileOrder}, with the headings the layout shows. */
    public FileLines linesWithHeadings(int page) {
        List<PlacedLine> lines = read(page, () -> stripper(false).placedLines(document, page));
        return new FileLines(lines.stream().map(PlacedLine::text).toList(), Headings.in(lines));
    }

    /** Whether the page has columns side by side, so that {@link #lines} mixes them. */
    public boolean hasColumns(int page) {
        return Columns.sideBySide(words(page));
    }

    /** A picture of the page. */
    public byte[] png(int page) {
        return read(page, () -> {
            PDFRenderer renderer = renderer();
            renderer.setSubsamplingAllowed(true);
            BufferedImage image = renderer.renderImage(page - 1, scale(page), ImageType.RGB);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(image, "png", png);
            return png.toByteArray();
        });
    }

    @Override
    public void close() {
        guarded(() -> {
            document.close();
            return null;
        });
    }

    private static PDDocument load(Path file, PdfLimits limits) throws IOException {
        if (Files.size(file) > limits.maxBytes()) {
            throw new PdfRefusedException(TOO_LARGE);
        }
        try {
            return Loader.loadPDF(file.toFile(), IOUtils.createTempFileOnlyStreamCache());
        } catch (InvalidPasswordException locked) {
            throw new PdfRefusedException(ENCRYPTED);
        }
    }

    private void checkAccepted() {
        // Also refuses a file that opens with an empty password.
        if (document.isEncrypted()) {
            throw new PdfRefusedException(ENCRYPTED);
        }
        if (guarded(this::pageCount) > limits.maxPages()) {
            throw new PdfRefusedException(TOO_MANY_PAGES);
        }
    }

    private <T> T read(int page, Work<T> work) {
        if (page < 1 || page > pageCount()) {
            throw new IllegalArgumentException("No page " + page);
        }
        return guarded(() -> {
            deadline.check();
            ContentSize.check(document.getPage(page - 1), limits.maxContentBytesPerPage());
            return work.run();
        });
    }

    private WordStripper stripper(boolean byPosition) {
        return new WordStripper(byPosition, deadline, limits.maxCharactersPerPage());
    }

    private PDFRenderer renderer() {
        return new PDFRenderer(document) {
            @Override
            protected PageDrawer createPageDrawer(PageDrawerParameters parameters) throws IOException {
                return new PageDrawer(parameters) {
                    @Override
                    protected void processOperator(Operator operator, List<COSBase> operands)
                            throws IOException {
                        deadline.check();
                        super.processOperator(operator, operands);
                    }
                };
            }
        };
    }

    private float scale(int page) {
        PDRectangle box = document.getPage(page - 1).getCropBox();
        double largest = Math.sqrt(limits.maxImagePixels() / ((double) box.getWidth() * box.getHeight()));
        double longest = MAX_IMAGE_SIDE / (double) Math.max(box.getWidth(), box.getHeight());
        return (float) Math.min(IMAGE_DPI / 72, Math.min(largest, longest));
    }

    private static <T> T guarded(Work<T> work) {
        try {
            return work.run();
        } catch (PdfRefusedException refused) {
            throw refused;
        } catch (IOException | RuntimeException broken) {
            throw new PdfRefusedException(UNREADABLE);
        } catch (OutOfMemoryError | StackOverflowError tooBig) {
            // The backstop for what the limits cannot count, such as a vast picture in a page.
            throw new PdfRefusedException(TOO_COMPLEX);
        }
    }
}
