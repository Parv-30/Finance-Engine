package com.financeengine.filings.internal.pdf;

import java.time.Duration;

/**
 * How much of a file is accepted.
 *
 * @param timeout counted from opening the file, for all the work done with it
 * @param maxContentBytesPerPage the page's drawing instructions once unpacked
 * @param maxImagePixels a larger page is drawn smaller
 */
public record PdfLimits(long maxBytes, int maxPages, Duration timeout, int maxCharactersPerPage,
        long maxContentBytesPerPage, long maxImagePixels) {

    public static final PdfLimits DEFAULTS = new PdfLimits(
            80L * 1024 * 1024, 1_000, Duration.ofMinutes(2), 100_000, 10L * 1024 * 1024, 6_000_000);
}
