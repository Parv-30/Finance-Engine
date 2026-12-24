package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The statements a company is judged on: consolidated if it has any, else standalone, never both.
 * The one exception is a bank's bad-loan ratio, see {@link #netBadLoans()}.
 * Y is the latest; an earlier year is the one ending in the same month that many years before.
 * Every getter gives null for what is unknown.
 */
final class ChosenFigures {

    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    private final ReportingBasis basis;
    private final List<AnnualFigures> statements;
    private final AnnualFigures latest;
    private final BigDecimal companyAloneBadLoans;

    ChosenFigures(ScoringInput input) {
        boolean consolidated = !input.consolidated().isEmpty();
        statements = consolidated ? input.consolidated() : input.standalone();
        latest = statements.stream()
                .max(Comparator.comparing(AnnualFigures::periodEnd)).orElse(null);
        basis = consolidated ? ReportingBasis.CONSOLIDATED : ReportingBasis.STANDALONE;
        companyAloneBadLoans = companyAloneBadLoans(input);
    }

    /** Group results often leave the ratio out; the bank's own statement of that day has it. */
    private BigDecimal companyAloneBadLoans(ScoringInput input) {
        if (input.kind() != CompanyKind.BANK || standalone() || latest == null || y(FigureItem.NET_NPA_PERCENT) != null) {
            return null;
        }
        return input.standalone().stream()
                .filter(statement -> statement.periodEnd().equals(latest.periodEnd()))
                .findFirst()
                .map(statement -> statement.values().get(FigureItem.NET_NPA_PERCENT))
                .orElse(null);
    }

    /** Of Y; a bank's may come from the standalone statement of the same period end. */
    BigDecimal netBadLoans() {
        return companyAloneBadLoans != null
                ? companyAloneBadLoans : y(FigureItem.NET_NPA_PERCENT);
    }

    boolean badLoansCompanyAlone() {
        return companyAloneBadLoans != null;
    }

    Optional<ReportingBasis> basis() {
        return Optional.ofNullable(latest).map(found -> basis);
    }

    boolean standalone() {
        return basis == ReportingBasis.STANDALONE;
    }

    Optional<LocalDate> periodEnd() {
        return Optional.ofNullable(latest).map(AnnualFigures::periodEnd);
    }

    /** Of Y. */
    Optional<LocalDate> publishedOn() {
        return Optional.ofNullable(latest).flatMap(AnnualFigures::publishedOn);
    }

    BigDecimal y(FigureItem item) {
        return yearsBefore(0, item);
    }

    BigDecimal yearsBefore(int years, FigureItem item) {
        if (latest == null) {
            return null;
        }
        YearMonth wanted = YearMonth.from(latest.periodEnd()).minusYears(years);
        return statements.stream()
                .filter(statement -> YearMonth.from(statement.periodEnd()).equals(wanted))
                .findFirst()
                .map(statement -> statement.values().get(item))
                .orElse(null);
    }

    /** Of Y and Y-1. */
    BigDecimal average(FigureItem item) {
        BigDecimal now = y(item);
        BigDecimal before = yearsBefore(1, item);
        return now == null || before == null ? null : mean(now, before);
    }

    static BigDecimal mean(BigDecimal first, BigDecimal second) {
        return first.add(second).divide(TWO, MathContext.DECIMAL128);
    }

    /** Null when any of them is unknown. */
    static BigDecimal sum(BigDecimal... values) {
        BigDecimal total = BigDecimal.ZERO;
        for (BigDecimal value : values) {
            if (value == null) {
                return null;
            }
            total = total.add(value);
        }
        return total;
    }
}
