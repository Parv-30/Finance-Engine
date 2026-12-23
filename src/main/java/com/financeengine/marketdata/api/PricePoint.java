package com.financeengine.marketdata.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * @param adjustedClose the close on today's share basis, unrounded; null if an action without a
 *        factor lies after the date, so that it cannot be worked out
 */
public record PricePoint(LocalDate date, BigDecimal close, BigDecimal adjustedClose) {
}
