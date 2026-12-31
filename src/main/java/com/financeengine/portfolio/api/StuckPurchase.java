package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A SIP purchase that is still pending long after its date. */
public record StuckPurchase(UUID transactionId, int schemeCode, String fundName, LocalDate tradeDate,
        BigDecimal amount) {
}
