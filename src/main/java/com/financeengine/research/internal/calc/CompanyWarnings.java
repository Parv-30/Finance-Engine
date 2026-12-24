package com.financeengine.research.internal.calc;

import static com.financeengine.research.internal.calc.ChosenFigures.sum;
import static com.financeengine.research.internal.calc.FigureItem.*;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** The warning signs of RFC 0005. A rule whose figures are unknown raises nothing. */
final class CompanyWarnings {

    private static final BigDecimal MOST_DEBT_TO_EQUITY = BigDecimal.valueOf(2);
    private static final BigDecimal LEAST_INTEREST_COVER = new BigDecimal("1.5");
    private static final BigDecimal MOST_NET_NPA = BigDecimal.valueOf(3);

    private CompanyWarnings() {
    }

    static Set<Warning> of(ChosenFigures figures, ScoringInput input, boolean stale) {
        Set<Warning> warnings = EnumSet.noneOf(Warning.class);
        BigDecimal profit = figures.y(PROFIT_AFTER_TAX);
        BigDecimal equity = figures.y(EQUITY);
        BigDecimal revenue = figures.y(REVENUE);
        BigDecimal earlierRevenue = figures.yearsBefore(1, REVENUE);
        BigDecimal badLoans = figures.y(NET_NPA_PERCENT);
        add(warnings, Warning.LOSS, profit != null && profit.signum() < 0);
        add(warnings, Warning.EQUITY_NOT_POSITIVE, equity != null && equity.signum() <= 0);
        add(warnings, Warning.REVENUE_DOWN, revenue != null && earlierRevenue != null
                && revenue.compareTo(earlierRevenue) < 0);
        add(warnings, Warning.HIGH_NPA, badLoans != null && badLoans.compareTo(MOST_NET_NPA) > 0);
        add(warnings, Warning.STATEMENT_HELD, input.statementHeld());
        add(warnings, Warning.POSSIBLE_MISSING_ACTION, input.possibleMissingAction());
        add(warnings, Warning.STALE, stale);
        // lending is a lender's business: borrowing and cash paid out are not signs of trouble there
        if (input.kind() == CompanyKind.GENERAL) {
            add(warnings, Warning.HIGH_DEBT, highDebt(figures));
            add(warnings, Warning.LOW_INTEREST_COVER, thinCover(figures));
            add(warnings, Warning.PROFIT_WITHOUT_CASH, profitWithoutCash(figures));
        }
        return Collections.unmodifiableSet(warnings);
    }

    private static boolean profitWithoutCash(ChosenFigures figures) {
        BigDecimal profit = figures.y(PROFIT_AFTER_TAX);
        BigDecimal cash = figures.y(OPERATING_CASH_FLOW);
        return profit != null && profit.signum() > 0 && cash != null && cash.signum() < 0;
    }

    private static boolean highDebt(ChosenFigures figures) {
        BigDecimal debt = sum(figures.y(BORROWINGS_LONG), figures.y(BORROWINGS_SHORT));
        BigDecimal equity = figures.y(EQUITY);
        return debt != null && equity != null && equity.signum() > 0
                && debt.compareTo(equity.multiply(MOST_DEBT_TO_EQUITY)) > 0;
    }

    private static boolean thinCover(ChosenFigures figures) {
        BigDecimal costs = figures.y(FINANCE_COSTS);
        BigDecimal earnings = sum(figures.y(PROFIT_BEFORE_TAX), costs);
        return earnings != null && costs.signum() > 0
                && earnings.compareTo(costs.multiply(LEAST_INTEREST_COVER)) < 0;
    }

    private static void add(Set<Warning> warnings, Warning warning, boolean raised) {
        if (raised) {
            warnings.add(warning);
        }
    }
}
