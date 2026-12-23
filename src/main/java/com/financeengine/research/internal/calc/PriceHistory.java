package com.financeengine.research.internal.calc;

import com.financeengine.marketdata.api.NavPoint;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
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
        BigDecimal high = BigDecimal.ZERO;
        BigDecimal worst = BigDecimal.ZERO;
        for (BigDecimal price : prices.subMap(from, true, to, true).values()) {
            high = high.max(price);
            worst = worst.max(high.subtract(price).divide(high, PRECISION));
        }
        return worst.movePointRight(2);
    }
}
