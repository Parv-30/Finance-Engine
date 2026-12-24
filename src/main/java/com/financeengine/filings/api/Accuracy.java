package com.financeengine.filings.api;

/** How well the PDF reader and automatic acceptance do, measured against XBRL (RFC 0006). */
public interface Accuracy {

    /** Works it out from what is stored. Changes nothing. */
    AccuracyReport report();
}
