package com.financeengine.research.internal.calc;

/**
 * The statement items scoring reads, named as in RFC 0005. Money is in rupees; per share values,
 * percentages and share counts are unscaled.
 */
public enum FigureItem {
    REVENUE, FINANCE_COSTS, PROFIT_BEFORE_TAX, PROFIT_AFTER_TAX, PROFIT_OWNERS, EPS_BASIC,
    TOTAL_ASSETS, EQUITY, MINORITY_INTEREST, BORROWINGS_LONG, BORROWINGS_SHORT,
    OPERATING_CASH_FLOW, SHARES_OUTSTANDING, ADVANCES, NET_NPA_PERCENT, CAPITAL_ADEQUACY_PERCENT
}
