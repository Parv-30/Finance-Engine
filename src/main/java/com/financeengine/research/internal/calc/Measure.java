package com.financeengine.research.internal.calc;

import static com.financeengine.research.internal.calc.ChosenFigures.sum;
import static com.financeengine.research.internal.calc.FigureItem.*;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Optional;

/**
 * What one metric comes to before the scorecard is applied (RFC 0005). A missing input is checked
 * first, so that a known bad value is only declared when everything the metric needs is there.
 */
record Measure(BigDecimal value, BigDecimal fixedScore) {

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final int GROWTH_YEARS = 3;
    // drops the last-digit noise of the cube root, which would otherwise turn 72.375 into 72.37
    private static final int GROWTH_PLACES = 20;
    // how long after a period end its report may still have come out, when the day is not known
    private static final int PUBLICATION_MONTHS = 6;
    private static final Measure UNKNOWN = new Measure(null, null);
    private static final Measure BAD = new Measure(null, BigDecimal.ZERO);
    private static final Measure BEST = new Measure(null, BigDecimal.valueOf(100));

    static Measure of(Metric metric, ChosenFigures figures, ScoringInput input) {
        return switch (metric) {
            case ROE -> returnOnEquity(figures);
            case ROCE -> returnOnCapital(figures);
            case ROA -> returnOnAssets(figures);
            case REVENUE_CAGR -> growth(figures, REVENUE);
            case PROFIT_CAGR -> growth(figures, PROFIT_AFTER_TAX);
            case ADVANCES_CAGR -> growth(figures, ADVANCES);
            case DEBT_TO_EQUITY -> debtToEquity(figures);
            case INTEREST_COVER -> interestCover(figures);
            case NET_NPA -> reported(figures.y(NET_NPA_PERCENT));
            case CAPITAL_ADEQUACY -> reported(figures.y(CAPITAL_ADEQUACY_PERCENT));
            case PRICE_TO_EARNINGS -> priceToEarnings(figures, input);
            case PRICE_TO_BOOK -> priceToBook(figures, input);
        };
    }

    /** The score between the rule's two ends, linear; empty when unknown. */
    Optional<BigDecimal> score(Scorecard.Rule rule) {
        if (value == null) {
            return Optional.ofNullable(fixedScore);
        }
        BigDecimal position = value.subtract(rule.zero()).movePointRight(2)
                .divide(rule.full().subtract(rule.zero()), PRECISION);
        return Optional.of(position.max(BigDecimal.ZERO).min(BigDecimal.valueOf(100)));
    }

    private static Measure reported(BigDecimal value) {
        return value == null ? UNKNOWN : new Measure(value, null);
    }

    private static Measure ratio(BigDecimal top, BigDecimal bottom) {
        return reported(top.divide(bottom, PRECISION));
    }

    private static Measure percent(BigDecimal top, BigDecimal bottom) {
        return ratio(top.movePointRight(2), bottom);
    }

    private static Measure returnOnEquity(ChosenFigures figures) {
        BigDecimal profit = ownersProfit(figures);
        BigDecimal average = figures.average(EQUITY);
        if (profit == null || average == null) {
            return UNKNOWN;
        }
        boolean wipedOut = figures.y(EQUITY).signum() <= 0
                || figures.yearsBefore(1, EQUITY).signum() <= 0;
        return wipedOut ? BAD : percent(profit, average);
    }

    /** A standalone statement has no other owners, so all of its profit is theirs. */
    private static BigDecimal ownersProfit(ChosenFigures figures) {
        BigDecimal profit = figures.y(PROFIT_OWNERS);
        return profit == null && figures.standalone() ? figures.y(PROFIT_AFTER_TAX) : profit;
    }

    private static Measure returnOnCapital(ChosenFigures figures) {
        BigDecimal earnings = sum(figures.y(PROFIT_BEFORE_TAX), figures.y(FINANCE_COSTS));
        BigDecimal now = capitalEmployed(figures, 0);
        BigDecimal before = capitalEmployed(figures, 1);
        if (earnings == null || now == null || before == null) {
            return UNKNOWN;
        }
        // a loss over negative capital would otherwise look like a high return
        return now.signum() <= 0 || before.signum() <= 0
                ? BAD : percent(earnings, ChosenFigures.mean(now, before));
    }

    private static BigDecimal capitalEmployed(ChosenFigures figures, int yearsBefore) {
        BigDecimal funds = sum(figures.yearsBefore(yearsBefore, EQUITY),
                figures.yearsBefore(yearsBefore, BORROWINGS_LONG),
                figures.yearsBefore(yearsBefore, BORROWINGS_SHORT));
        BigDecimal minority = figures.yearsBefore(yearsBefore, MINORITY_INTEREST);
        // only a company with other owners in its group reports a minority interest
        return funds == null || minority == null ? funds : funds.add(minority);
    }

    private static Measure returnOnAssets(ChosenFigures figures) {
        BigDecimal profit = figures.y(PROFIT_AFTER_TAX);
        BigDecimal assets = figures.average(TOTAL_ASSETS);
        return profit == null || assets == null || assets.signum() <= 0
                ? UNKNOWN : percent(profit, assets);
    }

    private static Measure growth(ChosenFigures figures, FigureItem item) {
        BigDecimal now = figures.y(item);
        BigDecimal before = figures.yearsBefore(GROWTH_YEARS, item);
        if (now == null || before == null || before.signum() <= 0) {
            return UNKNOWN;
        }
        if (now.signum() < 0) {
            return BAD;
        }
        if (now.signum() == 0) {
            return new Measure(BigDecimal.valueOf(-100), null);
        }
        return reported(YearlyReturn.percent(before, now, GROWTH_YEARS)
                .setScale(GROWTH_PLACES, RoundingMode.HALF_UP));
    }

    private static Measure debtToEquity(ChosenFigures figures) {
        BigDecimal debt = sum(figures.y(BORROWINGS_LONG), figures.y(BORROWINGS_SHORT));
        BigDecimal equity = figures.y(EQUITY);
        if (debt == null || equity == null) {
            return UNKNOWN;
        }
        return equity.signum() <= 0 ? BAD : ratio(debt, equity);
    }

    private static Measure interestCover(ChosenFigures figures) {
        BigDecimal profit = figures.y(PROFIT_BEFORE_TAX);
        BigDecimal costs = figures.y(FINANCE_COSTS);
        if (profit == null || costs == null || costs.signum() < 0) {
            return UNKNOWN;
        }
        return costs.signum() == 0 ? BEST : ratio(profit.add(costs), costs);
    }

    private static Measure priceToEarnings(ChosenFigures figures, ScoringInput input) {
        BigDecimal earnings = figures.y(EPS_BASIC);
        BigDecimal factor = earningsFactor(figures, input);
        if (earnings == null || factor == null) {
            return UNKNOWN;
        }
        return earnings.signum() <= 0 ? BAD
                : ratio(input.price().orElseThrow().close(), earnings.multiply(factor));
    }

    private static Measure priceToBook(ChosenFigures figures, ScoringInput input) {
        BigDecimal equity = figures.y(EQUITY);
        BigDecimal shares = figures.y(SHARES_OUTSTANDING);
        BigDecimal factor = figures.periodEnd()
                .map(end -> factor(input, end)).orElse(null);
        if (equity == null || shares == null || shares.signum() <= 0 || factor == null) {
            return UNKNOWN;
        }
        // close / (equity / shares x factor), with a single division
        return equity.signum() <= 0 ? BAD
                : ratio(input.price().orElseThrow().close().multiply(shares),
                        equity.multiply(factor));
    }

    /**
     * A published report already restates earnings per share for a split or bonus made before it,
     * so the adjustment starts at publication. When that day is not known and an action followed
     * the period end closely, there is no telling which side of it the figure is on.
     */
    private static BigDecimal earningsFactor(ChosenFigures figures, ScoringInput input) {
        LocalDate end = figures.periodEnd().orElse(null);
        // a break since the period end leaves earnings unusable, whenever they were published
        BigDecimal sinceEnd = end == null ? null : factor(input, end);
        if (sinceEnd == null) {
            return null;
        }
        Optional<LocalDate> published = figures.publishedOn();
        if (published.isPresent()) {
            return factor(input, published.get());
        }
        BigDecimal sinceWindow = factor(input, end.plusMonths(PUBLICATION_MONTHS));
        boolean noAction = sinceWindow != null && sinceWindow.compareTo(sinceEnd) == 0;
        return noAction ? sinceEnd : null;
    }

    /** Null without a usable price on or before the date, or across a break in the series. */
    private static BigDecimal factor(ScoringInput input, LocalDate from) {
        return input.price()
                .filter(price -> !price.date().isAfter(input.asOf()) && price.close().signum() > 0)
                .flatMap(price -> price.perShareFactorFrom().apply(from))
                .orElse(null);
    }
}
