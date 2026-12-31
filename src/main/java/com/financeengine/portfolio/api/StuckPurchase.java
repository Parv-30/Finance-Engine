package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A SIP purchase that is still pending long after its date.
 *
 * @param why what is known about the reason, so that the owner is not told to doubt a payment when
 *         the app's own prices are what is missing
 */
public record StuckPurchase(UUID transactionId, int schemeCode, String fundName, LocalDate tradeDate,
        BigDecimal amount, Why why) {

    public enum Why {
        /** The fund's price history has not been loaded back to the date. */
        HISTORY_NOT_LOADED,
        /** The history is loaded, but no price can be given: not stored yet, or waiting for review. */
        PRICE_NOT_CERTAIN,
        /** The prices are all there and there are still no units. */
        UNEXPLAINED
    }
}
