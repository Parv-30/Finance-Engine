package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * A ranked fund with what its score was made from. Returns, worst fall and completeness are in
 * percent. The values are unrounded, so that ordering is not decided by rounding;
 * {@link #rounded()} gives them as shown.
 */
public record ScoredFund(int schemeCode, int categoryRank, int categorySize, BigDecimal score,
        BigDecimal return5y, BigDecimal return3y, BigDecimal worstFall, BigDecimal completeness,
        FundRisk risk) {

    static final Comparator<ScoredFund> BEST_FIRST =
            Comparator.comparing(ScoredFund::score, Comparator.reverseOrder())
                    .thenComparing(ScoredFund::return5y, Comparator.reverseOrder())
                    .thenComparingInt(ScoredFund::schemeCode);

    /** The highest of funds that may come from several categories. */
    public static List<ScoredFund> best(Collection<ScoredFund> funds, int limit) {
        return funds.stream().sorted(BEST_FIRST).limit(limit).toList();
    }

    public ScoredFund rounded() {
        return new ScoredFund(schemeCode, categoryRank, categorySize, twoPlaces(score),
                twoPlaces(return5y), twoPlaces(return3y), twoPlaces(worstFall),
                twoPlaces(completeness), risk.rounded());
    }

    private static BigDecimal twoPlaces(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
