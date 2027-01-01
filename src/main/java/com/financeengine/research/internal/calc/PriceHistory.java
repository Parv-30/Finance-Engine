package com.financeengine.research.internal.calc;

import com.financeengine.marketdata.api.NavPoint;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Optional;
import java.util.TreeMap;

/** One fund's prices as of a date, looking back five years. */
final class PriceHistory {

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final BigDecimal LARGEST_CHANGE = new BigDecimal("0.25");
    private static final int DAYS_A_PRICE_STANDS = 7;
    // a NAV comes about every business day, some 245 a year; no holiday run comes near 14 days
    private static final int LEAST_PRICES_A_YEAR = 220;
    private static final int LONGEST_GAP_DAYS = 14;

    private final int schemeCode;
    private final NavigableMap<LocalDate, BigDecimal> prices = new TreeMap<>();
    private final LocalDate asOf;

    PriceHistory(FundSeries series, LocalDate asOf) {
        this.schemeCode = series.schemeCode();
        this.asOf = asOf;
        for (NavPoint point : series.points()) {
            if (!point.date().isAfter(asOf)) {
                prices.put(point.date(), point.nav());
            }
        }
    }

    int schemeCode() {
        return schemeCode;
    }

    /** The last price on or before the date, if it is no more than seven days older. */
    Optional<Map.Entry<LocalDate, BigDecimal>> priceAt(LocalDate date) {
        return Optional.ofNullable(prices.floorEntry(date))
                .filter(price -> !price.getKey().isBefore(date.minusDays(DAYS_A_PRICE_STANDS)));
    }

    Optional<Map.Entry<LocalDate, BigDecimal>> priceYearsAgo(int years) {
        return priceAt(asOf.minusYears(years));
    }

    NavigableSet<LocalDate> datesWithin(int years) {
        return prices.navigableKeySet().subSet(asOf.minusYears(years), true, asOf, true);
    }

    /**
     * Whether each of the last {@code years} years has enough prices and no long hole, whatever
     * other funds have. Only for a fund that has a price that many years before the date.
     */
    boolean pricedRegularly(int years) {
        for (int year = 0; year < years; year++) {
            if (prices.subMap(asOf.minusYears(year + 1L), false, asOf.minusYears(year), true)
                    .size() < LEAST_PRICES_A_YEAR) {
                return false;
            }
        }
        LocalDate previous = null;
        for (LocalDate date : prices.tailMap(priceYearsAgo(years).orElseThrow().getKey(), true)
                .keySet()) {
            if (previous != null && ChronoUnit.DAYS.between(previous, date) > LONGEST_GAP_DAYS) {
                return false;
            }
            previous = date;
        }
        return true;
    }

    /** A price that is not positive counts too: no return can be worked out from it. */
    boolean jumpsBetween(LocalDate from, LocalDate to) {
        BigDecimal previous = null;
        for (BigDecimal price : prices.subMap(from, true, to, true).values()) {
            if (price.signum() <= 0 || previous != null && price.subtract(previous).abs()
                    .compareTo(previous.multiply(LARGEST_CHANGE)) > 0) {
                return true;
            }
            previous = price;
        }
        return false;
    }

    /** The largest drop from an earlier high to a later low, in percent. */
    BigDecimal worstFall(LocalDate from, LocalDate to) {
        return largestFall(from, to).size().movePointRight(2);
    }

    /**
     * Days from the low of the largest fall until the price was back at the high before it: zero if
     * there was no fall, null if it was not back by {@code to}.
     */
    Integer daysToRecover(LocalDate from, LocalDate to) {
        Fall fall = largestFall(from, to);
        if (fall.low() == null) {
            return 0;
        }
        return prices.subMap(fall.low(), false, to, true).entrySet().stream()
                .filter(price -> price.getValue().compareTo(fall.high()) >= 0)
                .findFirst()
                .map(price -> Math.toIntExact(ChronoUnit.DAYS.between(fall.low(), price.getKey())))
                .orElse(null);
    }

    /** {@code low} is null if the price never fell. */
    private record Fall(BigDecimal size, BigDecimal high, LocalDate low) {
    }

    /** Of two falls as large as each other the later, so that one not won back is not missed. */
    private Fall largestFall(LocalDate from, LocalDate to) {
        BigDecimal high = BigDecimal.ZERO;
        Fall largest = new Fall(BigDecimal.ZERO, null, null);
        boolean wonBack = false;
        for (var price : prices.subMap(from, true, to, true).entrySet()) {
            high = high.max(price.getValue());
            BigDecimal size = high.subtract(price.getValue()).divide(high, PRECISION);
            wonBack |= largest.low() != null && price.getValue().compareTo(largest.high()) >= 0;
            // staying at the low is the same fall, so an equal one counts only after winning back
            int standing = size.compareTo(largest.size());
            if (standing > 0 || standing == 0 && wonBack) {
                largest = new Fall(size, high, price.getKey());
                wonBack = false;
            }
        }
        return largest;
    }
}
