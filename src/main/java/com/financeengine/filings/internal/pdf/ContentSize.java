package com.financeengine.filings.internal.pdf;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.List;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.filter.FlateFilterDecoderStream;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDStream;

/**
 * PDFBox unpacks a page's instructions into memory in one piece, so their size is counted first,
 * without keeping them. They are unpacked by PDFBox's own decoder: another one may read a damaged
 * or unusual header differently and count less than is later unpacked. Packings other than none and
 * Flate are refused.
 */
final class ContentSize {

    private ContentSize() {
    }

    static void check(PDPage page, long limit) throws IOException {
        long left = limit;
        for (Iterator<PDStream> streams = page.getContentStreams(); streams.hasNext(); ) {
            left = countDown(streams.next(), left);
        }
    }

    private static long countDown(PDStream stream, long left) throws IOException {
        List<COSName> filters = stream.getFilters();
        boolean packed = filters != null && !filters.isEmpty();
        if (packed && !filters.equals(List.of(COSName.FLATE_DECODE))) {
            throw tooComplex();
        }
        byte[] buffer = new byte[8192];
        try (InputStream raw = stream.getCOSObject().createRawInputStream();
                InputStream content = packed ? new FlateFilterDecoderStream(raw) : raw) {
            for (int read = content.read(buffer); read >= 0; read = content.read(buffer)) {
                left -= read;
                if (left < 0) {
                    throw tooComplex();
                }
            }
        }
        return left;
    }

    private static PdfRefusedException tooComplex() {
        return new PdfRefusedException(PdfRefusedException.Reason.TOO_COMPLEX);
    }
}
