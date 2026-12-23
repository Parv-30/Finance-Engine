package com.financeengine.portfolio.api;

/** A pending purchase has no units yet; a skipped one did not happen. Neither counts in any figure. */
public enum TransactionStatus {
    PENDING, ALLOTTED, SKIPPED
}
