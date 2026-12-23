package com.financeengine.marketdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A closing price as it was imported, not adjusted. */
public record Price(LocalDate date, BigDecimal close) {
}
