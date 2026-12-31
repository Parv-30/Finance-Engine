package com.financeengine.portfolio.internal.calc;

import com.financeengine.portfolio.api.NoReturnReason;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.ToIntFunction;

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
    /** A sum this small beside its terms is zero: the rate only touches, or two rates are one. */
    private static final BigDecimal NOISE = new BigDecimal("1E-20");
    /** Factors closer than this give the same rate, so the search stops dividing. */
    private static final BigDecimal FINEST = new BigDecimal("1E-13");

    /** Null when the flows have no rate, or more than one, within the searched range. */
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

    /** Why {@link #of} gives no rate for these flows; only for flows it gives none for. */
    static NoReturnReason whyNone(List<CashFlow> allFlows) {
        List<CashFlow> flows = allFlows.stream().filter(flow -> flow.amount().signum() != 0).toList();
        if (flows.isEmpty()) {
            return NoReturnReason.NOTHING_COUNTED;
        }
        if (!changesSign(flows)) {
            return NoReturnReason.ONE_WAY;
        }
        LocalDate first = flows.stream().map(CashFlow::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate last = flows.stream().map(CashFlow::date).max(LocalDate::compareTo).orElseThrow();
        if (first.equals(last)) {
            return NoReturnReason.SAME_DAY;
        }
        List<Term> terms = terms(flows, last);
        // nothing left on any date: every rate fits, and a search for them would not end
        if (terms.isEmpty() || rates(terms) > 0) {
            return NoReturnReason.SEVERAL_ANSWERS;
        }
        // an odd number of sign changes means a rate exists, so it is outside the range
        if (signChanges(terms) % 2 == 0) {
            return NoReturnReason.NO_ANSWER;
        }
        // far above every rate the sum has the sign of the earliest flow, the last term
        return point(terms, HIGHEST_FACTOR).sign() == terms.getLast().coefficient().signum()
                ? NoReturnReason.TOO_LOW : NoReturnReason.TOO_HIGH;
    }

    private static boolean changesSign(List<CashFlow> flows) {
        return flows.stream().anyMatch(flow -> flow.amount().signum() > 0)
                && flows.stream().anyMatch(flow -> flow.amount().signum() < 0);
    }

    /** Null when both ends of the range give the same sign, or more than one rate fits. */
    private static BigDecimal solve(List<CashFlow> flows, LocalDate last) {
        ToIntFunction<BigDecimal> sign = factor -> futureValue(flows, last, factor).signum();
        if (sign.applyAsInt(LOWEST_FACTOR) == sign.applyAsInt(HIGHEST_FACTOR)
                || hasSeveralRates(terms(flows, last))) {
            return null;
        }
        return bisect(sign, LOWEST_FACTOR, HIGHEST_FACTOR);
    }

    private static BigDecimal bisect(ToIntFunction<BigDecimal> sign, BigDecimal from, BigDecimal to) {
        BigDecimal low = from;
        BigDecimal high = to;
        int lowSign = sign.applyAsInt(low);
        while (high.subtract(low).compareTo(TOLERANCE) >= 0) {
            BigDecimal middle = low.add(high).divide(TWO, PRECISION);
            if (sign.applyAsInt(middle) == lowSign) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return low.add(high).divide(TWO, PRECISION);
    }

    /** {@code coefficient * q^power}; lists of them are ordered by power, one for each. */
    private record Term(int power, BigDecimal coefficient) {
    }

    private static List<Term> terms(List<CashFlow> flows, LocalDate last) {
        Map<Integer, BigDecimal> byPower = new TreeMap<>();
        for (CashFlow flow : flows) {
            byPower.merge(Math.toIntExact(ChronoUnit.DAYS.between(flow.date(), last)),
                    flow.amount(), BigDecimal::add);
        }
        return byPower.entrySet().stream()
                .filter(entry -> entry.getValue().signum() != 0)
                .map(entry -> new Term(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * By Descartes' rule there are no more rates than sign changes, so a history of buys followed by
     * its value needs no search.
     */
    private static boolean hasSeveralRates(List<Term> terms) {
        return signChanges(terms) > 1 && rates(terms) > 1;
    }

    /** The rates in the searched range, counted no further than two. */
    private static int rates(List<Term> terms) {
        Point low = point(terms, LOWEST_FACTOR);
        RootCount count = new RootCount(low.sign());
        scan(terms, low, point(terms, HIGHEST_FACTOR), count);
        return count.roots;
    }

    private static int signChanges(List<Term> terms) {
        int changes = 0;
        for (int i = 1; i < terms.size(); i++) {
            if (terms.get(i).coefficient().signum() != terms.get(i - 1).coefficient().signum()) {
                changes++;
            }
        }
        return changes;
    }

    /**
     * Halves the interval until each piece provably holds no root, or is provably rising or falling
     * and so holds at most one. The signs at the ends of the pieces then give the number of roots.
     * The proof is Taylor's theorem about the middle, with a bound on the second derivative.
     */
    private static void scan(List<Term> terms, Point from, Point to, RootCount count) {
        if (count.roots > 1) {
            return;
        }
        Point middle = point(terms, from.factor().add(to.factor()).divide(TWO, PRECISION));
        BigDecimal half = to.factor().subtract(from.factor()).divide(TWO, PRECISION);
        // both parts only grow with the factor, so their ends bound the second derivative
        BigDecimal bend = to.bendUp().subtract(from.bendDown())
                .max(to.bendDown().subtract(from.bendUp()));
        BigDecimal slope = middle.slope().abs();
        BigDecimal reach = bend.multiply(half, PRECISION);
        BigDecimal furthest = slope.add(reach.divide(TWO, PRECISION)).multiply(half, PRECISION);
        if (middle.value().abs().compareTo(furthest) > 0 || slope.compareTo(reach) > 0
                || half.compareTo(FINEST) < 0) {
            count.add(to.sign());
        } else {
            scan(terms, from, middle, count);
            scan(terms, middle, to, count);
        }
    }

    /**
     * The sum at one factor, its slope, and its second derivative split into what the positive and
     * the negative terms give.
     */
    private record Point(BigDecimal factor, int sign, BigDecimal value, BigDecimal slope,
            BigDecimal bendUp, BigDecimal bendDown) {
    }

    private static Point point(List<Term> terms, BigDecimal factor) {
        BigDecimal value = BigDecimal.ZERO;
        BigDecimal size = BigDecimal.ZERO;
        BigDecimal slope = BigDecimal.ZERO;
        BigDecimal up = BigDecimal.ZERO;
        BigDecimal down = BigDecimal.ZERO;
        BigDecimal power = BigDecimal.ONE;
        int reached = 0;
        for (Term term : terms) {
            power = power.multiply(factor.pow(term.power() - reached, PRECISION), PRECISION);
            reached = term.power();
            BigDecimal part = term.coefficient().multiply(power, PRECISION);
            BigDecimal first = part.multiply(BigDecimal.valueOf(reached), PRECISION);
            BigDecimal second = first.multiply(BigDecimal.valueOf(reached - 1L), PRECISION).abs();
            value = value.add(part, PRECISION);
            size = size.add(part.abs(), PRECISION);
            slope = slope.add(first, PRECISION);
            if (part.signum() > 0) {
                up = up.add(second, PRECISION);
            } else {
                down = down.add(second, PRECISION);
            }
        }
        int sign = value.abs().compareTo(size.multiply(NOISE, PRECISION)) <= 0 ? 0 : value.signum();
        BigDecimal square = factor.multiply(factor, PRECISION);
        return new Point(factor, sign, value, slope.divide(factor, PRECISION),
                up.divide(square, PRECISION), down.divide(square, PRECISION));
    }

    /** Counts roots from signs met in rising order of factor; a run of zeros is one root. */
    private static final class RootCount {

        private int previous;
        private int roots;

        private RootCount(int first) {
            previous = first;
            roots = first == 0 ? 1 : 0;
        }

        private void add(int sign) {
            if (sign == 0 ? previous != 0 : sign == -previous) {
                roots++;
            }
            previous = sign;
        }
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
