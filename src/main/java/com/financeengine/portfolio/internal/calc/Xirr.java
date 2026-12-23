package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * The yearly return as Excel's XIRR defines it, in percent. A short period is one under 365 days,
 * where a yearly rate says little.
 *
 * <p>It is solved for the daily growth factor {@code q = (1+r)^(1/365)}, because that needs only
 * whole powers and so no {@code double}.
 */
public record Xirr(BigDecimal percent, boolean shortPeriod) {

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal LOWEST_FACTOR = new BigDecimal("0.98");
    private static final BigDecimal HIGHEST_FACTOR = new BigDecimal("1.01");
    private static final BigDecimal TOLERANCE = new BigDecimal("1E-15");
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final int DAYS_A_YEAR = 365;

    /** Null when the flows have no rate within the searched range. */
    static Xirr of(List<CashFlow> allFlows) {
        List<CashFlow> flows = allFlows.stream().filter(flow -> flow.amount().signum() != 0).toList();
        if (!changesSign(flows)) {
            return null;
        }
        LocalDate first = flows.stream().map(CashFlow::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate last = flows.stream().map(CashFlow::date).max(LocalDate::compareTo).orElseThrow();
        if (first.equals(last)) {
            return null;
        }
        BigDecimal factor = solve(flows, last);
        if (factor == null) {
            return null;
        }
        BigDecimal percent = factor.pow(DAYS_A_YEAR, PRECISION)
                .subtract(BigDecimal.ONE)
                .movePointRight(2)
                .setScale(2, RoundingMode.HALF_UP);
        return new Xirr(percent, ChronoUnit.DAYS.between(first, last) < DAYS_A_YEAR);
    }

    private static boolean changesSign(List<CashFlow> flows) {
        return flows.stream().anyMatch(flow -> flow.amount().signum() > 0)
                && flows.stream().anyMatch(flow -> flow.amount().signum() < 0);
    }

    /** Bisection; null when both ends of the range give the same sign. */
    private static BigDecimal solve(List<CashFlow> flows, LocalDate last) {
        BigDecimal low = LOWEST_FACTOR;
        BigDecimal high = HIGHEST_FACTOR;
        int lowSign = futureValue(flows, last, low).signum();
        if (lowSign == futureValue(flows, last, high).signum()) {
            return null;
        }
        while (high.subtract(low).compareTo(TOLERANCE) >= 0) {
            BigDecimal middle = low.add(high).divide(TWO, PRECISION);
            if (futureValue(flows, last, middle).signum() == lowSign) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low.add(high).divide(TWO, PRECISION);
    }

    /** Every flow grown to the last date at the daily factor; zero at the rate sought. */
    private static BigDecimal futureValue(List<CashFlow> flows, LocalDate last, BigDecimal factor) {
        BigDecimal sum = BigDecimal.ZERO;
        for (CashFlow flow : flows) {
            int days = Math.toIntExact(ChronoUnit.DAYS.between(flow.date(), last));
            sum = sum.add(flow.amount().multiply(factor.pow(days, PRECISION), PRECISION), PRECISION);
        }
        return sum;
    }
}
