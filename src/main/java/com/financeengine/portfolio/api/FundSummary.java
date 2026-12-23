package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** @param navDate the date of the price the value uses; null if the fund has none */
public record FundSummary(int schemeCode, BigDecimal units, LocalDate navDate, Figures figures) {
}
