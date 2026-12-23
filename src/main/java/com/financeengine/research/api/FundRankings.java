package com.financeengine.research.api;

import java.util.Optional;

/** The best funds of a group by their past (RFC 0004), calculated on request. */
public interface FundRankings {

    int MAX_LIMIT = 100;

    /**
     * @param category one of the group's {@link Ranking#categories() categories}, or empty for all
     * @param limit 1 to {@value #MAX_LIMIT}
     * @throws UnknownCategoryException if the category is not one of the group
     */
    Ranking top(FundGroup group, Optional<String> category, int limit);
}
