package com.financeengine.marketdata.internal.nav.parse;

/** A data row that is to be held for review. */
public record HeldLine(int lineNumber, String rawLine, HoldReason reason) {
}
