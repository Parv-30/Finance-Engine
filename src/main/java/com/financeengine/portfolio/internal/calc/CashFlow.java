package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Money paid (negative) or received (positive) on a date. */
record CashFlow(LocalDate date, BigDecimal amount) {
}
