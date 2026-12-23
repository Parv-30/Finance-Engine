package com.financeengine.research.api;

import com.financeengine.filings.api.Industry;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The owner's filters.
 *
 * @param industries the only ones wanted; empty for all
 * @param minimumScores 0 to 100, by component
 * @param excludedWarnings a company with any of these fails
 * @param excludeStale whether old figures or an old price fail a company
 */
public record ScreenRules(Set<Industry> industries, Map<Component, BigDecimal> minimumScores,
        Set<CompanyWarning> excludedWarnings, boolean excludeStale) {

    private static final BigDecimal HIGHEST = BigDecimal.valueOf(100);

    public ScreenRules {
        if (industries == null || minimumScores == null || excludedWarnings == null) {
            throw new InvalidScreenException("Rules need industries, minimum scores and warnings");
        }
        industries = inOrder(Industry.class, industries);
        excludedWarnings = inOrder(CompanyWarning.class, excludedWarnings);
        Map<Component, BigDecimal> minimums = new EnumMap<>(Component.class);
        minimumScores.forEach((component, score) -> {
            if (component == null || score == null || score.signum() < 0
                    || score.compareTo(HIGHEST) > 0) {
                throw new InvalidScreenException("A minimum score is from 0 to 100");
            }
            minimums.put(component, score);
        });
        minimumScores = Collections.unmodifiableMap(minimums);
    }

    private static <E extends Enum<E>> Set<E> inOrder(Class<E> type, Set<E> values) {
        Set<E> ordered = EnumSet.noneOf(type);
        for (E value : values) {
            if (value == null) {
                throw new InvalidScreenException("A rule cannot be blank");
            }
            ordered.add(value);
        }
        return Collections.unmodifiableSet(ordered);
    }
}
