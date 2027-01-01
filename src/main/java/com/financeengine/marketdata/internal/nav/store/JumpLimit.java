package com.financeengine.marketdata.internal.nav.store;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * How far a price may move from the fund's earlier one before it is held.
 *
 * @param percent the largest move, up or down, between prices up to a week apart; twice this is
 *         allowed over a longer gap
 * @param maxGapDays prices further apart than this are not compared
 */
record JumpLimit(BigDecimal percent, int maxGapDays) {

    private static final int DAYS_OF_ONE_LIMIT = 7;
    // The last digit of a tiny NAV is a large part of it.
    private static final BigDecimal SMALLEST_MOVE = new BigDecimal("0.01");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * @param from the price compared with, on either side of {@code date}
     * @param lastSeen the date of the fund's price nearest to {@code date} on that side, held ones
     *         included, so that a level held day after day does not pass once the accepted price is far
     */
    boolean isExceeded(BigDecimal from, LocalDate fromDate, LocalDate lastSeen, BigDecimal nav, LocalDate date) {
        if (!isInReach(lastSeen, date)) {
            return false;
        }
        BigDecimal allowed = days(fromDate, date) > DAYS_OF_ONE_LIMIT ? percent.add(percent) : percent;
        BigDecimal move = nav.subtract(from).abs();
        return move.compareTo(SMALLEST_MOVE) > 0
                && move.multiply(HUNDRED).compareTo(from.multiply(allowed)) > 0;
    }

    /** Whether prices of the two dates are close enough to be compared. */
    boolean isInReach(LocalDate one, LocalDate other) {
        return days(one, other) <= maxGapDays;
    }

    private static long days(LocalDate one, LocalDate other) {
        return Math.abs(ChronoUnit.DAYS.between(one, other));
    }
}
