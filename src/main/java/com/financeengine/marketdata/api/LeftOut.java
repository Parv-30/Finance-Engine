package com.financeengine.marketdata.api;

/**
 * How many funds under one heading were left out for one reason.
 *
 * @param category the heading line, as in {@link ListedFund}
 */
public record LeftOut(String category, LeftOutReason reason, int count) {
}
