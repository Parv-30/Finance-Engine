package com.financeengine.interests.internal.suggest;

import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** The existing fund ranking by past returns, used only to order funds that match equally. */
final class FundOrder {

    private FundOrder() {
    }

    static boolean loaded(FundRankings rankings) {
        return Arrays.stream(FundGroup.values())
                .allMatch(group -> rankings.top(group, Optional.empty(), 1).state() == RankingState.READY);
    }

    /** The score of each ranked fund by scheme code, the best of each category; only once loaded. */
    static Map<String, BigDecimal> scores(FundRankings rankings) {
        Map<String, BigDecimal> scores = new HashMap<>();
        for (FundGroup group : FundGroup.values()) {
            Ranking whole = rankings.top(group, Optional.empty(), 1);
            // Category by category, as one list holds only so many funds.
            for (String category : whole.categories()) {
                for (RankedFund fund : rankings.top(group, Optional.of(category), FundRankings.MAX_LIMIT).funds()) {
                    scores.put(Integer.toString(fund.schemeCode()), fund.score());
                }
            }
        }
        return scores;
    }
}
