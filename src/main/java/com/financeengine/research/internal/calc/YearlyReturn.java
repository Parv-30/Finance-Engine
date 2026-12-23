package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.MathContext;

/** The yearly rate that turns one price into another over a number of years, in percent. */
final class YearlyReturn {

    private static final MathContext PRECISION = MathContext.DECIMAL128;

    private YearlyReturn() {
    }

    /** Both prices must be positive. */
    static BigDecimal percent(BigDecimal start, BigDecimal end, int years) {
        BigDecimal growth = end.divide(start, PRECISION);
        return root(growth, years).subtract(BigDecimal.ONE).movePointRight(2);
    }

    /**
     * Newton's method. The first guess is never below the root (Bernoulli), so the guesses only
     * fall, and the first one that does not is as close as the precision allows.
     */
    private static BigDecimal root(BigDecimal value, int degree) {
        BigDecimal n = BigDecimal.valueOf(degree);
        BigDecimal others = BigDecimal.valueOf(degree - 1L);
        BigDecimal guess = BigDecimal.ONE.add(
                value.subtract(BigDecimal.ONE).divide(n, PRECISION), PRECISION);
        while (true) {
            BigDecimal next = others.multiply(guess)
                    .add(value.divide(guess.pow(degree - 1, PRECISION), PRECISION))
                    .divide(n, PRECISION);
            if (next.compareTo(guess) >= 0) {
                return guess;
            }
            guess = next;
        }
    }
}
