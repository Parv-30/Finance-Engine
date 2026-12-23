package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * What to change in a transaction; a null leaves that part as it is.
 *
 * @param units units from the statement
 * @param skipped true if the debit did not happen, false to count it again
 */
public record TransactionChange(LocalDate tradeDate, BigDecimal amount, BigDecimal units, Boolean skipped) {
}
