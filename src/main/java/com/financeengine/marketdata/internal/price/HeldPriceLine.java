package com.financeengine.marketdata.internal.price;

/** @param price what the line says, if the owner could accept it; else null */
record HeldPriceLine(int lineNumber, String rawLine, String reason, PriceRow price) {

    static final String CONFLICTING_IN_FILE = "the file gives different closes for this ISIN and date";
    static final String DIFFERS_FROM_STORED = "differs from the stored close for this ISIN and date";

    static HeldPriceLine unusable(int lineNumber, String rawLine, String reason) {
        return new HeldPriceLine(lineNumber, rawLine, reason, null);
    }

    static HeldPriceLine of(PriceRow row, String reason) {
        return new HeldPriceLine(row.lineNumber(), row.rawLine(), reason, row);
    }
}
