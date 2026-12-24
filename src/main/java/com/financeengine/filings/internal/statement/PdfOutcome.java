package com.financeengine.filings.internal.statement;

import java.util.List;

/** @param notes for a comparison, where the reading differs from what is accepted */
public record PdfOutcome(Kind kind, List<String> notes) {

    public enum Kind {
        HELD, COMPARED, UNCHANGED
    }
}
