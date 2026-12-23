package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.pdf.StatementPart;

/**
 * A printed row, as either reading sees it.
 *
 * @param label the row without its figures and note number
 * @param current as printed, null if blank
 */
record Row(StatementPart part, int page, String text, String label, String current, String previous) {

    boolean hasFigures() {
        return current != null || previous != null;
    }
}
