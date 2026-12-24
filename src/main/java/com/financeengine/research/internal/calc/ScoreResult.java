package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A company's scores. A component missing from the map is unknown. Values are unrounded;
 * {@link #rounded()} gives them as shown and stored. Warnings are in the order of their
 * declaration.
 *
 * @param capitalNotIncluded a lender's risk score was worked out without capital adequacy
 * @param badLoansCompanyAlone a bank's bad-loan ratio is from the standalone statement, though
 *        the other figures are consolidated
 */
public record ScoreResult(String scorecardVersion, Optional<ReportingBasis> basis,
        Optional<LocalDate> periodEnd, List<MetricScore> metrics,
        Map<ScoreComponent, BigDecimal> components, Optional<BigDecimal> overall,
        Set<Warning> warnings, boolean staleFigures, boolean stalePrice,
        boolean capitalNotIncluded, boolean badLoansCompanyAlone) {

    public ScoreResult {
        metrics = List.copyOf(metrics);
        components = inOrder(components);
    }

    public Optional<MetricScore> metric(Metric metric) {
        return metrics.stream().filter(found -> found.metric() == metric).findFirst();
    }

    /** Completeness is this out of {@link #totalMetrics()}. */
    public int knownMetrics() {
        return (int) metrics.stream().filter(found -> found.score().isPresent()).count();
    }

    public int totalMetrics() {
        return metrics.size();
    }

    public ScoreResult rounded() {
        Map<ScoreComponent, BigDecimal> shown = new EnumMap<>(ScoreComponent.class);
        components.forEach((component, score) -> shown.put(component, twoPlaces(score)));
        List<MetricScore> shownMetrics = metrics.stream()
                .map(found -> new MetricScore(found.metric(),
                        found.value().map(ScoreResult::twoPlaces),
                        found.score().map(ScoreResult::twoPlaces)))
                .toList();
        return new ScoreResult(scorecardVersion, basis, periodEnd, shownMetrics, shown,
                overall.map(ScoreResult::twoPlaces), warnings, staleFigures, stalePrice,
                capitalNotIncluded, badLoansCompanyAlone);
    }

    private static Map<ScoreComponent, BigDecimal> inOrder(Map<ScoreComponent, BigDecimal> scores) {
        Map<ScoreComponent, BigDecimal> ordered = new EnumMap<>(ScoreComponent.class);
        ordered.putAll(scores);
        return Collections.unmodifiableMap(ordered);
    }

    private static BigDecimal twoPlaces(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
