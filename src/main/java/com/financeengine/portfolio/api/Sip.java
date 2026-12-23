package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A monthly plan. The end date is null while it has none. */
public record Sip(UUID id, int schemeCode, BigDecimal amount, int dayOfMonth, LocalDate startDate,
        LocalDate endDate) {
}
