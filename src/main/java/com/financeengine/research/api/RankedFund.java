package com.financeengine.research.api;

import java.math.BigDecimal;

/**
 * A fund and what its score was made from. Returns, worst fall and completeness are in percent, and
 * every decimal has two places. The last four describe the ride and are not part of the score.
 *
 * @param volatility how much the monthly returns varied, as a yearly figure; null if too few prices
 * @param lowestYearReturn the worst of the one-year returns ending in each month; null if too few
 * @param middleYearReturn the middle one of them; null with the lowest
 * @param recoveryDays days from the low of the worst fall back to the high before it: zero if there
 *        was no fall, null if the price is not back yet
 */
public record RankedFund(int position, int schemeCode, String name, String category, int categoryRank,
        int categorySize, BigDecimal score, BigDecimal return5y, BigDecimal return3y, BigDecimal worstFall,
        BigDecimal completeness, BigDecimal volatility, BigDecimal lowestYearReturn, BigDecimal middleYearReturn,
        Integer recoveryDays) {
}
