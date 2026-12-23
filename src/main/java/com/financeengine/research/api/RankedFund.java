package com.financeengine.research.api;

import java.math.BigDecimal;

/**
 * A fund and what its score was made from. Returns, worst fall and completeness are in percent, and
 * every decimal has two places.
 */
public record RankedFund(int position, int schemeCode, String name, String category, int categoryRank,
        int categorySize, BigDecimal score, BigDecimal return5y, BigDecimal return3y, BigDecimal worstFall,
        BigDecimal completeness) {
}
