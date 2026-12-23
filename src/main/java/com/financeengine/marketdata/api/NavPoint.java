package com.financeengine.marketdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The price of a scheme on one date, with every digit the source gave. */
public record NavPoint(LocalDate date, BigDecimal nav) {
}
