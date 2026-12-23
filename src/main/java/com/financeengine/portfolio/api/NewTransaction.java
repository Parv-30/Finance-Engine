package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A lump sum or a redemption.
 *
 * @param amount money paid, or for a sell the money received
 * @param units null to work them out from the price; required for a sell
 */
public record NewTransaction(int schemeCode, TransactionKind kind, LocalDate tradeDate, BigDecimal amount,
        BigDecimal units) {
}
