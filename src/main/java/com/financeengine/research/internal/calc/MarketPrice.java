package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;

/**
 * A closing price. {@code perShareFactorFrom} gives the factor that brings a per share figure of a
 * date to this price, or nothing when the price series breaks in between. The date may be after
 * the price date: the actions in between are then taken back out, by dividing by their factors.
 */
public record MarketPrice(LocalDate date, BigDecimal close,
        Function<LocalDate, Optional<BigDecimal>> perShareFactorFrom) {
}
