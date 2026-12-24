package com.financeengine.filings.internal.statement;

/** Takes in what the PDF reader read. Nothing it makes is accepted: the owner decides. */
public interface PdfStatements {

    /** The reason every statement read from a PDF is held. */
    String OWNER_DECIDES = "read from a PDF by code: held until the owner decides";

    /** Must be called inside a transaction: it locks the company until that ends. */
    PdfOutcome offer(PdfReading reading);
}
