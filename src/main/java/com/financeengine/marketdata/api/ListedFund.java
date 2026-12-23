package com.financeengine.marketdata.api;

/**
 * A stored fund.
 *
 * @param category the heading line of the publisher's file, such as
 *         {@code Open Ended Schemes(Equity Scheme - Large Cap Fund)}; may be null
 */
public record ListedFund(int schemeCode, String name, String category) {
}
