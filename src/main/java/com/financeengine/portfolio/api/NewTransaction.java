package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A lump sum or a redemption.
 *
 * @param amount money paid, or for a sell the money received
 * @param units null to work them out from the price; required for a sell
 * @param requestKey one for each filled-in form, sent again on a retry so that nothing is added twice;
 *     null to add each time
 */
public record NewTransaction(int schemeCode, TransactionKind kind, LocalDate tradeDate, BigDecimal amount,
        BigDecimal units, UUID requestKey) {

    public NewTransaction(int schemeCode, TransactionKind kind, LocalDate tradeDate, BigDecimal amount,
            BigDecimal units) {
        this(schemeCode, kind, tradeDate, amount, units, null);
    }
}
