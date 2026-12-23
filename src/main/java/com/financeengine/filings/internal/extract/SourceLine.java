package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.StatementPart;

/**
 * A printed line a figure came from.
 *
 * @param component which part of a combined item, {@code whole} for a single line, null if the
 *     line matched no label
 * @param currentToken as printed, null if blank
 */
public record SourceLine(StatementPart part, int page, String component, String text,
        String currentToken, String previousToken) {
}
