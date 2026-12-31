package com.financeengine.web.internal.research;

import com.financeengine.research.api.Ranking;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A ranking as sent: decimals are strings, without exponents. */
record FundRankingResponse(String state, LocalDate asOf, List<String> categories, Map<String, Integer> excluded,
        int unclassified, List<Fund> funds) {

    record Fund(int position, int schemeCode, String name, String category, int categoryRank, int categorySize,
            String score, String return5y, String return3y, String worstFall, String completeness, String volatility,
            String lowestYearReturn,
            String middleYearReturn, Integer recoveryDays) {
    }

    static FundRankingResponse of(Ranking ranking) {
        Map<String, Integer> excluded = new LinkedHashMap<>();
        ranking.excluded().forEach((reason, count) -> excluded.put(reason.name(), count));
        List<Fund> funds = ranking.funds().stream()
                .map(fund -> new Fund(fund.position(), fund.schemeCode(), fund.name(), fund.category(),
                        fund.categoryRank(), fund.categorySize(), fund.score().toPlainString(),
                        fund.return5y().toPlainString(), fund.return3y().toPlainString(),
                        fund.worstFall().toPlainString(),
                        fund.completeness().toPlainString(),
                        plain(fund.volatility()), plain(fund.lowestYearReturn()), plain(fund.middleYearReturn()),
                        fund.recoveryDays()))
                .toList();
        return new FundRankingResponse(ranking.state().name(), ranking.asOf(), ranking.categories(), excluded,
                ranking.unclassified(), funds);
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
