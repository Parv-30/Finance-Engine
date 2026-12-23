package com.financeengine.research.api;

/** What could go wrong, found by rules over the figures. */
public enum CompanyWarning {
    LOSS, EQUITY_NOT_POSITIVE, HIGH_DEBT, LOW_INTEREST_COVER, REVENUE_DOWN, PROFIT_WITHOUT_CASH,
    HIGH_NPA, STATEMENT_HELD, POSSIBLE_MISSING_ACTION, STALE
}
