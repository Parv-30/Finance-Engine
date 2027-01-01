package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param dayOfMonth 1 to 31; a shorter month uses its last day
 * @param endDate null for no end
 * @param requestKey one for each filled-in form, sent again on a retry so that nothing is added twice;
 *     null to add each time
 */
public record NewSip(int schemeCode, BigDecimal amount, int dayOfMonth, LocalDate startDate, LocalDate endDate,
        UUID requestKey) {

    public NewSip(int schemeCode, BigDecimal amount, int dayOfMonth, LocalDate startDate, LocalDate endDate) {
        this(schemeCode, amount, dayOfMonth, startDate, endDate, null);
    }
}
