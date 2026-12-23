package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param dayOfMonth 1 to 31; a shorter month uses its last day
 * @param endDate null for no end
 */
public record NewSip(int schemeCode, BigDecimal amount, int dayOfMonth, LocalDate startDate, LocalDate endDate) {
}
