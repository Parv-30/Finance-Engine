package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;

public record HistoryPoint(LocalDate date, BigDecimal invested, BigDecimal value) {
}
