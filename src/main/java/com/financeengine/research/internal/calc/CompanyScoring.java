package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * Scores one company by a scorecard (RFC 0005). A score is an ordering by these rules, not a
 * probability of profit.
 */
public final class CompanyScoring {

    private static final MathContext PRECISION = MathContext.DECIMAL128;

    private CompanyScoring() {
    }

    public static ScoreResult score(Scorecard card, StaleLimits limits, ScoringInput input) {
        ChosenFigures figures = new ChosenFigures(input);
        List<Scorecard.Rule> rules = card.metrics(input.kind());
        List<MetricScore> metrics = rules.stream()
                .map(rule -> metric(rule, figures, input)).toList();
        Map<ScoreComponent, BigDecimal> components = components(rules, metrics);
        LocalDate oldestPeriod = input.asOf().minusMonths(limits.figureMonths());
        LocalDate oldestPrice = input.asOf().minusDays(limits.priceDays());
        boolean staleFigures = figures.periodEnd()
                .map(end -> end.isBefore(oldestPeriod)).orElse(false);
        boolean stalePrice = input.price()
                .map(price -> price.date().isBefore(oldestPrice)).orElse(false);
        return new ScoreResult(card.version(), figures.basis(), figures.periodEnd(), metrics,
                components, overall(card, components),
                CompanyWarnings.of(figures, input, staleFigures || stalePrice),
                staleFigures, stalePrice, capitalNotIncluded(metrics, components),
                figures.badLoansCompanyAlone());
    }

    private static MetricScore metric(Scorecard.Rule rule, ChosenFigures figures,
            ScoringInput input) {
        Measure measure = Measure.of(rule.metric(), figures, input);
        return new MetricScore(rule.metric(), Optional.ofNullable(measure.value()),
                measure.score(rule));
    }

    /**
     * The mean of a component's metrics, left out if any one of them is unknown. Capital adequacy
     * is the exception: result files do not give it for a bank.
     */
    private static Map<ScoreComponent, BigDecimal> components(List<Scorecard.Rule> rules,
            List<MetricScore> metrics) {
        Map<ScoreComponent, BigDecimal> means = new EnumMap<>(ScoreComponent.class);
        for (ScoreComponent component : ScoreComponent.values()) {
            List<Optional<BigDecimal>> scores = IntStream.range(0, rules.size())
                    .filter(index -> rules.get(index).component() == component)
                    .filter(index -> !unknownCapital(metrics.get(index)))
                    .mapToObj(index -> metrics.get(index).score())
                    .toList();
            if (!scores.isEmpty() && scores.stream().allMatch(Optional::isPresent)) {
                BigDecimal total = scores.stream().map(Optional::orElseThrow)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                means.put(component,
                        total.divide(BigDecimal.valueOf(scores.size()), PRECISION));
            }
        }
        return means;
    }

    private static boolean unknownCapital(MetricScore found) {
        return found.metric() == Metric.CAPITAL_ADEQUACY && found.score().isEmpty();
    }

    private static boolean capitalNotIncluded(List<MetricScore> metrics,
            Map<ScoreComponent, BigDecimal> components) {
        return components.containsKey(ScoreComponent.RISK)
                && metrics.stream().anyMatch(CompanyScoring::unknownCapital);
    }

    /** The weighted sum, only when all four components are known. */
    private static Optional<BigDecimal> overall(Scorecard card,
            Map<ScoreComponent, BigDecimal> components) {
        if (components.size() < ScoreComponent.values().length) {
            return Optional.empty();
        }
        return Optional.of(components.entrySet().stream()
                .map(entry -> entry.getValue().multiply(card.weight(entry.getKey())))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .movePointLeft(2));
    }
}
