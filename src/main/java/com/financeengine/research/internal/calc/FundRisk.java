package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * How bumpy a fund's last five years were; shown beside the score and no part of it. Worked out on
 * the prices a month apart, so that funds priced at weekends compare with those that are not.
 * Volatility and returns are in percent and null when too many months lack a price.
 *
 * @param recoveryDays see {@link PriceHistory#daysToRecover}
 */
public record FundRisk(BigDecimal volatility, BigDecimal lowestYearReturn, BigDecimal middleYearReturn,
        Integer recoveryDays) {

    static final FundRisk UNKNOWN = new FundRisk(null, null, null, null);

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final int MONTHS = 60;
    private static final int MONTHS_IN_YEAR = 12;
    // nine in ten of the 60 monthly and the 49 one-year returns
    private static final int LEAST_MONTHLY_RETURNS = 54;
    private static final int LEAST_YEARLY_RETURNS = 44;

    /** Only for a fund that has a price five years before {@code asOf} and on it. */
    static FundRisk of(PriceHistory history, LocalDate asOf) {
        // the dates the worst fall is worked out between
        LocalDate start = history.priceYearsAgo(MONTHS / MONTHS_IN_YEAR).orElseThrow().getKey();
        LocalDate end = history.priceAt(asOf).orElseThrow().getKey();
        List<Optional<BigDecimal>> monthly = IntStream.rangeClosed(0, MONTHS)
                .mapToObj(month -> history.priceAt(asOf.minusMonths(MONTHS - month))
                        .map(Map.Entry::getValue))
                .toList();
        List<BigDecimal> months = returns(monthly, 1);
        List<BigDecimal> years = returns(monthly, MONTHS_IN_YEAR).stream().sorted().toList();
        boolean enoughYears = years.size() >= LEAST_YEARLY_RETURNS;
        return new FundRisk(months.size() >= LEAST_MONTHLY_RETURNS ? yearlyDeviation(months) : null,
                enoughYears ? years.getFirst() : null,
                enoughYears ? middle(years) : null,
                history.daysToRecover(start, end));
    }

    FundRisk rounded() {
        return new FundRisk(twoPlaces(volatility), twoPlaces(lowestYearReturn), twoPlaces(middleYearReturn),
                recoveryDays);
    }

    /** The return, in percent, over each span of this many months that has a price at both ends. */
    private static List<BigDecimal> returns(List<Optional<BigDecimal>> monthly, int months) {
        List<BigDecimal> returns = new ArrayList<>();
        for (int end = months; end < monthly.size(); end++) {
            Optional<BigDecimal> first = monthly.get(end - months);
            Optional<BigDecimal> last = monthly.get(end);
            if (first.isPresent() && last.isPresent()) {
                returns.add(last.get().divide(first.get(), PRECISION).subtract(BigDecimal.ONE).movePointRight(2));
            }
        }
        return returns;
    }

    /** The sample standard deviation of monthly returns, times the square root of 12. */
    private static BigDecimal yearlyDeviation(List<BigDecimal> returns) {
        BigDecimal mean = returns.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(returns.size()), PRECISION);
        BigDecimal squares = returns.stream()
                .map(value -> value.subtract(mean).pow(2, PRECISION))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return squares.multiply(BigDecimal.valueOf(MONTHS_IN_YEAR))
                .divide(BigDecimal.valueOf(returns.size() - 1L), PRECISION)
                .sqrt(PRECISION);
    }

    private static BigDecimal middle(List<BigDecimal> sorted) {
        int half = sorted.size() / 2;
        return sorted.size() % 2 == 1 ? sorted.get(half)
                : ChosenFigures.mean(sorted.get(half - 1), sorted.get(half));
    }

    private static BigDecimal twoPlaces(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }
}
