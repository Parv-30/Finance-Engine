package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;

/**
 * Decides what happens to each row of a file, given what is stored. Writes nothing.
 *
 * <p>A real price is a NAV above zero. A zero NAV is never stored: it is held if its scheme has a
 * real price for that date or an earlier one, and skipped otherwise. Prices count whether stored or
 * anywhere in the same file.
 *
 * <p>A key with no stored NAV is blocked if the file gives it two different real prices, or if a
 * conflict is already recorded for it. All its rows are held and nothing is stored for it.
 *
 * <p>A row is ignored if the owner turned its value down for its key, by replacing it or by
 * rejecting it in a conflict that has since got a price, unless it is the stored value again.
 *
 * <p>The order of rows makes no difference to which prices are stored and which rows are held.
 */
final class NavSorting {

    /** Rows to insert, in key order. */
    final NavigableMap<NavKey, NavRow> inserts = new TreeMap<>();
    /** Rows that agree with what will be stored; only these may describe their scheme. */
    final List<NavRow> accepted = new ArrayList<>();
    final List<HeldLine> held = new ArrayList<>();
    /** Rows of blocked keys, held so that the conflict is recorded against the key. */
    final List<NavRow> conflicting = new ArrayList<>();
    /** The key of each zero row that is skipped. */
    final List<NavKey> skippedZeros = new ArrayList<>();

    private final Map<NavKey, BigDecimal> stored;

    private NavSorting(Map<NavKey, BigDecimal> stored) {
        this.stored = stored;
    }

    int heldCount() {
        return held.size() + conflicting.size();
    }

    /**
     * @param stored the stored NAVs for the file's keys
     * @param recordedConflicts the file's keys that already have a recorded conflict
     * @param turnedDown the values the owner turned down, by key
     * @param firstStoredPrice the earliest stored real price date of each scheme with a zero row
     */
    static NavSorting of(ParsedNavFile file, LocalDate today, Map<NavKey, BigDecimal> stored,
            Set<NavKey> recordedConflicts, Map<NavKey, Set<BigDecimal>> turnedDown,
            Map<Integer, LocalDate> firstStoredPrice) {
        NavSorting sorting = new NavSorting(stored);
        sorting.held.addAll(file.unreadable());
        List<NavRow> dated = new ArrayList<>();
        for (NavRow row : file.rows()) {
            if (row.date().isAfter(today)) {
                sorting.hold(row, HoldReason.FUTURE_DATE);
            } else if (!sorting.isTurnedDown(row, turnedDown)) {
                dated.add(row);
            }
        }
        List<NavRow> prices = dated.stream().filter(row -> row.nav().signum() > 0).toList();
        Set<NavKey> blocked = blocked(prices, stored.keySet(), recordedConflicts);
        List<NavRow> zeros = new ArrayList<>();
        for (NavRow row : dated) {
            if (blocked.contains(NavKey.of(row))) {
                sorting.conflicting.add(row);
            } else if (row.nav().signum() == 0) {
                zeros.add(row);
            } else {
                sorting.addPrice(row);
            }
        }
        sorting.addZeros(zeros, prices, firstStoredPrice);
        return sorting;
    }

    // Without a stored price there is nothing the value lost to, so the row is judged as usual.
    private boolean isTurnedDown(NavRow row, Map<NavKey, Set<BigDecimal>> turnedDown) {
        NavKey key = NavKey.of(row);
        BigDecimal known = stored.get(key);
        return known != null && known.compareTo(row.nav()) != 0
                && turnedDown.getOrDefault(key, Set.of()).contains(row.nav());
    }

    private static Set<NavKey> blocked(List<NavRow> prices, Set<NavKey> storedKeys, Set<NavKey> recordedConflicts) {
        Set<NavKey> blocked = new HashSet<>(recordedConflicts);
        Map<NavKey, BigDecimal> first = new HashMap<>();
        for (NavRow row : prices) {
            BigDecimal other = first.putIfAbsent(NavKey.of(row), row.nav());
            if (other != null && other.compareTo(row.nav()) != 0) {
                blocked.add(NavKey.of(row));
            }
        }
        blocked.removeAll(storedKeys);
        return blocked;
    }

    // A key that is not stored and not blocked has one price, however often the file repeats it.
    private void addPrice(NavRow row) {
        NavKey key = NavKey.of(row);
        BigDecimal known = stored.get(key);
        if (known == null) {
            inserts.putIfAbsent(key, row);
            accepted.add(row);
        } else if (known.compareTo(row.nav()) == 0) {
            accepted.add(row);
        } else {
            hold(row, HoldReason.DIFFERS_FROM_STORED);
        }
    }

    // Called once every price in the file is known.
    private void addZeros(List<NavRow> zeros, List<NavRow> prices, Map<Integer, LocalDate> firstStoredPrice) {
        Map<Integer, LocalDate> firstPrice = new TreeMap<>(firstStoredPrice);
        prices.forEach(price -> firstPrice.merge(price.schemeCode(), price.date(),
                (one, other) -> one.isBefore(other) ? one : other));
        for (NavRow row : zeros) {
            LocalDate first = firstPrice.get(row.schemeCode());
            if (first != null && first.isBefore(row.date())) {
                holdAsGap(row, HoldReason.ZERO_AFTER_PRICE);
            } else if (stored.containsKey(NavKey.of(row)) || inserts.containsKey(NavKey.of(row))) {
                hold(row, HoldReason.DIFFERS_FROM_STORED);
            } else {
                skippedZeros.add(NavKey.of(row));
            }
        }
    }

    // A row that may leave its fund without a price for its date.
    private void holdAsGap(NavRow row, HoldReason reason) {
        held.add(new HeldLine(row.lineNumber(), row.rawLine(), reason, row.schemeCode(), row.date()));
    }

    private void hold(NavRow row, HoldReason reason) {
        held.add(new HeldLine(row.lineNumber(), row.rawLine(), reason, null, null));
    }
}
