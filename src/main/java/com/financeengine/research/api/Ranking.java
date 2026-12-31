package com.financeengine.research.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * One group's list.
 *
 * @param asOf the date of the newest price used; while the history is not loaded, the date collected
 *         up to; null if there is none
 * @param categories all the categories of the group, whichever one was asked for
 * @param excluded how many funds were left out of the group, or of the category asked for
 * @param unclassified how many current funds are in no group, as their heading is not recognised
 */
public record Ranking(RankingState state, LocalDate asOf, List<String> categories,
        Map<Exclusion, Integer> excluded, int unclassified, List<RankedFund> funds) {
}
