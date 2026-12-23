package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * One metric. No score means unknown. A score without a value is a case that has no number to
 * show, such as a loss for price to earnings or no finance costs for interest cover.
 */
public record MetricScore(Metric metric, Optional<BigDecimal> value, Optional<BigDecimal> score) {
}
