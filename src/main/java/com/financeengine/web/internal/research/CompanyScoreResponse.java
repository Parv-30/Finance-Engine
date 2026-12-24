package com.financeengine.web.internal.research;

import com.financeengine.filings.api.Industry;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.ScoreMetric;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A company's scores as sent: decimals are strings, without exponents. Every component is named,
 * and null is unknown.
 */
record CompanyScoreResponse(Industry industry, FiguresBasis basis, LocalDate periodEnd,
        List<UUID> statementIds, Price price, List<Metric> metrics,
        Map<Component, String> components, String overall, int knownMetrics, int totalMetrics,
        Set<CompanyWarning> warnings, boolean staleFigures, boolean stalePrice,
        boolean capitalNotIncluded, boolean badLoansCompanyAlone, UUID badLoansStatementId) {

    record Price(LocalDate date, String close) {
    }

    record Metric(ScoreMetric metric, String value, String score) {
    }

    static CompanyScoreResponse of(CompanyScore score) {
        Map<Component, String> components = new EnumMap<>(Component.class);
        for (Component component : Component.values()) {
            components.put(component, text(score.components().get(component)));
        }
        return new CompanyScoreResponse(score.industry(), score.basis().orElse(null),
                score.periodEnd().orElse(null), score.statementIds(),
                score.price().map(price -> new Price(price.date(), text(price.close())))
                        .orElse(null),
                score.metrics().stream()
                        .map(metric -> new Metric(metric.metric(),
                                text(metric.value().orElse(null)),
                                text(metric.score().orElse(null))))
                        .toList(),
                components, text(score.overall().orElse(null)), score.knownMetrics(),
                score.totalMetrics(), score.warnings(), score.staleFigures(), score.stalePrice(),
                score.capitalNotIncluded(), score.badLoansCompanyAlone(),
                score.badLoansStatementId().orElse(null));
    }

    private static String text(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
