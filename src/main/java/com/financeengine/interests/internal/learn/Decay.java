package com.financeengine.interests.internal.learn;

import java.math.BigDecimal;
import java.math.MathContext;

/** {@code 2^(-days / halfLife)} in {@code BigDecimal}: a power of the root of a half. */
class Decay {

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal HALF = new BigDecimal("0.5");

    private final BigDecimal daily;

    Decay(int halfLifeDays) {
        if (halfLifeDays < 1) {
            throw new IllegalArgumentException("A half-life is at least one day");
        }
        this.daily = root(HALF, halfLifeDays);
    }

    /** A day that is yet to come counts as today. */
    BigDecimal after(long days) {
        return daily.pow(Math.toIntExact(Math.max(0, days)), PRECISION);
    }

    /**
     * Newton's method. The first guess is never below the root (Bernoulli), so the guesses only
     * fall, and the first one that does not is as close as the precision allows.
     */
    private static BigDecimal root(BigDecimal value, int degree) {
        BigDecimal n = BigDecimal.valueOf(degree);
        BigDecimal others = BigDecimal.valueOf(degree - 1L);
        BigDecimal guess = BigDecimal.ONE.add(value.subtract(BigDecimal.ONE).divide(n, PRECISION), PRECISION);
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
