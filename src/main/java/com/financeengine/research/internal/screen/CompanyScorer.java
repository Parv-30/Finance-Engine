package com.financeengine.research.internal.screen;

import com.financeengine.filings.api.Company;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.MetricValue;
import com.financeengine.research.api.PricePoint;
import com.financeengine.research.api.ScoreMetric;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.CompanyKind;
import com.financeengine.research.internal.calc.CompanyScoring;
import com.financeengine.research.internal.calc.MarketPrice;
import com.financeengine.research.internal.calc.ScoreResult;
import com.financeengine.research.internal.calc.Scorecard;
import com.financeengine.research.internal.calc.ScoringInput;
import com.financeengine.research.internal.calc.StaleLimits;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/** Scores one company from its facts, leaving out anything later than the date asked for. */
class CompanyScorer {

    private final Scorecard card;
    private final StaleLimits limits;
    private final CompanyFacts source;

    CompanyScorer(Scorecard card, StaleLimits limits, CompanyFacts source) {
        this.card = card;
        this.limits = limits;
        this.source = source;
    }

    Assessment assess(Company company, LocalDate asOf) {
        CompanyFacts.Facts facts = source.of(company, asOf);
        List<CompanyFacts.StatementFigures> consolidated = known(facts.consolidated(), asOf);
        List<CompanyFacts.StatementFigures> standalone = known(facts.standalone(), asOf);
        var price = facts.price().filter(found -> !found.date().isAfter(asOf));
        ScoreResult result = CompanyScoring.score(card, limits, new ScoringInput(
                CompanyKind.valueOf(company.industry().name()), figures(consolidated),
                figures(standalone), price, facts.statementHeld(), facts.possibleMissingAction(),
                asOf));
        // the calculation takes consolidated statements whenever there are any
        List<CompanyFacts.StatementFigures> used =
                consolidated.isEmpty() ? standalone : consolidated;
        return new Assessment(result, figures(used),
                shown(company, result.rounded(), used, price.map(CompanyScorer::point)
                        .orElse(null), badLoansStatement(result, standalone)));
    }

    /** Oldest first. */
    private static List<CompanyFacts.StatementFigures> known(
            List<CompanyFacts.StatementFigures> statements, LocalDate asOf) {
        return statements.stream()
                .filter(statement -> !statement.knownFrom().isAfter(asOf))
                .sorted(Comparator.comparing(statement -> statement.figures().periodEnd()))
                .toList();
    }

    private static List<AnnualFigures> figures(List<CompanyFacts.StatementFigures> statements) {
        return statements.stream().map(CompanyFacts.StatementFigures::figures).toList();
    }

    /** The one of the latest period end, which is where the calculation took the ratio from. */
    private static Optional<UUID> badLoansStatement(ScoreResult result,
            List<CompanyFacts.StatementFigures> standalone) {
        if (!result.badLoansCompanyAlone()) {
            return Optional.empty();
        }
        LocalDate end = result.periodEnd().orElseThrow();
        return standalone.stream()
                .filter(statement -> statement.figures().periodEnd().equals(end))
                .map(CompanyFacts.StatementFigures::statementId)
                .findFirst();
    }

    private static PricePoint point(MarketPrice price) {
        return new PricePoint(price.date(), price.close());
    }

    private static CompanyScore shown(Company company, ScoreResult result,
            List<CompanyFacts.StatementFigures> used, PricePoint price,
            Optional<UUID> badLoansStatementId) {
        Map<Component, BigDecimal> components = new EnumMap<>(Component.class);
        result.components().forEach((component, score) ->
                components.put(Component.valueOf(component.name()), score));
        return new CompanyScore(company.industry(),
                result.basis().map(basis -> FiguresBasis.valueOf(basis.name())),
                result.periodEnd(),
                used.stream().map(CompanyFacts.StatementFigures::statementId).toList(),
                Optional.ofNullable(price),
                result.metrics().stream()
                        .map(found -> new MetricValue(ScoreMetric.valueOf(found.metric().name()),
                                found.value(), found.score()))
                        .toList(),
                components, result.overall(), result.knownMetrics(), result.totalMetrics(),
                result.warnings().stream()
                        .map(warning -> CompanyWarning.valueOf(warning.name()))
                        .collect(Collectors.toSet()),
                result.staleFigures(), result.stalePrice(), result.capitalNotIncluded(),
                badLoansStatementId);
    }
}
