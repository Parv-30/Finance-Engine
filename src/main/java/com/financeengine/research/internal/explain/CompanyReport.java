package com.financeengine.research.internal.explain;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Company;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.ExplanationUnavailableException;
import com.financeengine.research.api.MetricValue;
import com.financeengine.research.api.ScoreMetric;
import com.financeengine.research.internal.calc.AnnualFigures;
import com.financeengine.research.internal.calc.FigureItem;
import com.financeengine.research.internal.screen.CompanyFacts;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Writes out what code worked out about one company. This is everything the model is told: nothing
 * of the portfolio, rule sets or shortlists, and no ids or prices.
 */
class CompanyReport {

    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final Companies companies;
    private final CompanyScores scores;
    private final CompanyFacts facts;

    CompanyReport(Companies companies, CompanyScores scores, CompanyFacts facts) {
        this.companies = companies;
        this.scores = scores;
        this.facts = facts;
    }

    /**
     * Empty if there is no such company.
     *
     * @throws ExplanationUnavailableException if it has no figures
     */
    Optional<FactsText> of(UUID companyId, LocalDate asOf) {
        return companies.company(companyId).map(company -> describe(company, asOf));
    }

    private FactsText describe(Company company, LocalDate asOf) {
        CompanyScore score = scores.score(company.id(), asOf).orElseThrow();
        List<AnnualFigures> used = used(company, score, asOf);
        if (used.isEmpty()) {
            throw new ExplanationUnavailableException("There are no figures to explain");
        }
        String name = company.name().replaceAll("\\R", " ");
        StringBuilder text = new StringBuilder();
        line(text, "Company: " + name);
        line(text, "Industry: " + words(company.industry()));
        line(text, "Money is in crore rupees. Scores run from 0 to 100.");
        score.basis().ifPresent(basis -> line(text, "Figures basis: " + words(basis)));
        used.forEach(year -> statement(text, year));
        scoring(text, score);
        warnings(text, score);
        return new FactsText(text.toString(), name,
                used.stream().map(AnnualFigures::periodEnd).toList());
    }

    /** The statements the score was worked out from, oldest first. */
    private List<AnnualFigures> used(Company company, CompanyScore score, LocalDate asOf) {
        CompanyFacts.Facts stored = facts.of(company, asOf);
        return java.util.stream.Stream
                .concat(stored.consolidated().stream(), stored.standalone().stream())
                .filter(statement -> score.statementIds().contains(statement.statementId()))
                .map(CompanyFacts.StatementFigures::figures)
                .sorted(java.util.Comparator.comparing(AnnualFigures::periodEnd))
                .toList();
    }

    private static void statement(StringBuilder text, AnnualFigures year) {
        line(text, "");
        line(text, "Annual statement for the year ended " + DAY.format(year.periodEnd()));
        // in the declared order: the map's own order differs from one start to the next
        for (FigureItem item : FigureItem.values()) {
            BigDecimal value = year.values().get(item);
            if (value != null) {
                line(text, figure(item, value));
            }
        }
    }

    private static String figure(FigureItem item, BigDecimal value) {
        return switch (item) {
            case EPS_BASIC -> "basic earnings per share: " + value.toPlainString() + " rupees";
            case SHARES_OUTSTANDING -> "shares outstanding: " + value.toPlainString();
            case NET_NPA_PERCENT -> "net bad loans: " + value.toPlainString() + " percent";
            case CAPITAL_ADEQUACY_PERCENT ->
                    "capital adequacy: " + value.toPlainString() + " percent";
            default -> words(item) + ": "
                    + value.movePointLeft(7).setScale(2, RoundingMode.HALF_UP).toPlainString()
                    + " crore rupees";
        };
    }

    private static void scoring(StringBuilder text, CompanyScore score) {
        line(text, "");
        line(text, "Metrics");
        score.metrics().forEach(metric -> line(text, metric(metric)));
        line(text, "");
        line(text, "Component scores");
        for (Component component : Component.values()) {
            line(text, words(component) + ": " + shown(score.components().get(component)));
        }
        line(text, "overall: " + shown(score.overall().orElse(null)));
    }

    private static String metric(MetricValue metric) {
        String value = metric.value()
                .map(found -> "value " + found.toPlainString() + " " + unit(metric.metric()) + ", ")
                .orElse("");
        String rest = metric.score()
                .map(found -> value + "score " + found.toPlainString())
                .orElse("unknown");
        return name(metric.metric()) + ": " + rest;
    }

    private static String name(ScoreMetric metric) {
        return switch (metric) {
            case ROE -> "return on equity";
            case ROCE -> "return on capital employed";
            case ROA -> "return on assets";
            case REVENUE_CAGR -> "yearly revenue growth";
            case PROFIT_CAGR -> "yearly profit growth";
            case ADVANCES_CAGR -> "yearly advances growth";
            case NET_NPA -> "net bad loans";
            default -> words(metric);
        };
    }

    private static String unit(ScoreMetric metric) {
        return switch (metric) {
            case DEBT_TO_EQUITY, INTEREST_COVER, PRICE_TO_EARNINGS, PRICE_TO_BOOK -> "times";
            default -> "percent";
        };
    }

    private static void warnings(StringBuilder text, CompanyScore score) {
        line(text, "");
        line(text, "Warnings");
        score.warnings().forEach(warning -> line(text, words(warning)));
        if (score.capitalNotIncluded()) {
            line(text, "capital adequacy is not part of the risk score");
        }
        if (score.badLoansCompanyAlone()) {
            line(text, "the net bad loans ratio is for the company alone, without subsidiaries");
        }
        if (score.warnings().isEmpty()) {
            line(text, "none");
        }
    }

    private static String shown(BigDecimal score) {
        return score == null ? "unknown" : score.toPlainString();
    }

    private static String words(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static void line(StringBuilder text, String line) {
        text.append(line).append('\n');
    }
}
