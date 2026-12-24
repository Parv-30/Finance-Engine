package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.DocumentKind;

/**
 * A stored reading with its file.
 *
 * @param reading without its reasons, which {@code clean} stands for
 * @param sha256 of the file, so that two readings of one file never count as two
 * @param clean the reader reported no problem
 */
public record ReadEvidence(PdfReading reading, String sha256, DocumentKind kind, boolean clean) {
}
