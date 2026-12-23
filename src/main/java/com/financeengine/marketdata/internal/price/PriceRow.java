package com.financeengine.marketdata.internal.price;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One acceptable line of a price file. */
record PriceRow(String isin, LocalDate date, BigDecimal close, int lineNumber, String rawLine) {
}
