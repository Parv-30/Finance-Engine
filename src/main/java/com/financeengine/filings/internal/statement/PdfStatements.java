package com.financeengine.filings.internal.statement;

/**
 * Takes in what the PDF reader read. What it makes is held for the owner, unless automatic
 * acceptance is switched on for the reader version and its conditions are met.
 */
public interface PdfStatements {

    /** The reason every statement read from a PDF is held. */
    String OWNER_DECIDES = "read from a PDF by code: held until the owner decides";

    /** Must be called inside a transaction: it locks the company until that ends. */
    PdfOutcome offer(PdfReading reading);
}
