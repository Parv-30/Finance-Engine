package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;

/**
 * A closing price. {@code perShareFactorFrom} gives the factor that brings a per share figure of a
 * period end to this price, or nothing when the price series breaks in between.
 */
public record MarketPrice(LocalDate date, BigDecimal close,
        Function<LocalDate, Optional<BigDecimal>> perShareFactorFrom) {
}
