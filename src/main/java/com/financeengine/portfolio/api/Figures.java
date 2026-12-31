package com.financeengine.portfolio.api;

import java.math.BigDecimal;

/**
 * @param value null, as are {@code gain} and {@code xirrPercent}, if a fund with units has no price
 * @param xirrPercent the yearly return; also null when there is none to give
 * @param shortPeriod true if the return is over less than 365 days
 * @param pending amount of the purchases not yet allotted, which no other figure counts
 * @param xirrReason why there is no yearly return; null when there is one
 */
public record Figures(BigDecimal invested, BigDecimal withdrawn, BigDecimal value, BigDecimal gain,
        BigDecimal xirrPercent, boolean shortPeriod, BigDecimal pending, NoReturnReason xirrReason) {
}
