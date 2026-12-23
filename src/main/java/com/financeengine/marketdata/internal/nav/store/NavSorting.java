package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Decides what happens to each row of a file, given what is stored. Writes nothing.
 *
 * <p>A real price is a NAV above zero. A zero NAV is never stored: it is held if its scheme has a
 * real price for that date or an earlier one, and skipped otherwise. Prices count whether stored or
 * anywhere in the same file, so the order of rows makes no difference.
 */
final class NavSorting {

    /** Rows to insert, in key order. */
    final NavigableMap<NavKey, NavRow> inserts = new TreeMap<>();
    /** Rows that agree with what will be stored; only these may describe their scheme. */
    final List<NavRow> accepted = new ArrayList<>();
    final List<HeldLine> held = new ArrayList<>();
    int skippedZero;

    private final Map<NavKey, BigDecimal> stored;

    private NavSorting(Map<NavKey, BigDecimal> stored) {
        this.stored = stored;
    }

    /**
     * @param stored the stored NAVs for the file's keys
     * @param firstStoredPrice the earliest stored real price date of each scheme with a zero row
     */
    static NavSorting of(ParsedNavFile file, LocalDate today, Map<NavKey, BigDecimal> stored,
            Map<Integer, LocalDate> firstStoredPrice) {
        NavSorting sorting = new NavSorting(stored);
        sorting.held.addAll(file.unreadable());
        List<NavRow> zeros = new ArrayList<>();
        // The first of the file's real prices for a key is the one that counts.
        for (NavRow row : file.rows()) {
            if (row.date().isAfter(today)) {
                sorting.hold(row, HoldReason.FUTURE_DATE);
            } else if (row.nav().signum() == 0) {
                zeros.add(row);
            } else {
                sorting.addPrice(row);
            }
        }
        sorting.addZeros(zeros, firstStoredPrice);
        return sorting;
    }

    private void addPrice(NavRow row) {
        NavKey key = NavKey.of(row);
        BigDecimal known = stored.get(key);
        if (known == null && inserts.containsKey(key)) {
            known = inserts.get(key).nav();
        }
        if (known == null) {
            inserts.put(key, row);
            accepted.add(row);
        } else if (known.compareTo(row.nav()) == 0) {
            accepted.add(row);
        } else {
            hold(row, HoldReason.DIFFERS_FROM_STORED);
        }
    }

    // Called once every price in the file is known.
    private void addZeros(List<NavRow> zeros, Map<Integer, LocalDate> firstStoredPrice) {
        Map<Integer, LocalDate> firstPrice = new TreeMap<>(firstStoredPrice);
        inserts.keySet().forEach(key -> firstPrice.merge(key.schemeCode(), key.date(),
                (one, other) -> one.isBefore(other) ? one : other));
        for (NavRow row : zeros) {
            LocalDate first = firstPrice.get(row.schemeCode());
            if (first != null && first.isBefore(row.date())) {
                hold(row, HoldReason.ZERO_AFTER_PRICE);
            } else if (stored.containsKey(NavKey.of(row)) || inserts.containsKey(NavKey.of(row))) {
                hold(row, HoldReason.DIFFERS_FROM_STORED);
            } else {
                skippedZero++;
            }
        }
    }

    private void hold(NavRow row, HoldReason reason) {
        held.add(new HeldLine(row.lineNumber(), row.rawLine(), reason));
    }
}
