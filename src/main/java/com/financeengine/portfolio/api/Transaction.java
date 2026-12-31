package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param sipId null unless a SIP created it, as is {@code dueDate}
 * @param units null while there are none, as is {@code unitsSource}
 * @param nav the price the units were worked out from, null unless they were; as is {@code navDate}
 * @param payment null until the owner says what became of a SIP payment
 */
public record Transaction(UUID id, UUID sipId, LocalDate dueDate, int schemeCode, TransactionKind kind,
        LocalDate tradeDate, BigDecimal amount, TransactionStatus status, BigDecimal units,
        UnitsSource unitsSource, BigDecimal nav, LocalDate navDate, PaymentStatus payment) {
}
