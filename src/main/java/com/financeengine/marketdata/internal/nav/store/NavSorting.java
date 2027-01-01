package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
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
 * <p>A new price that moves further than the {@link JumpLimit} from the last accepted price of its
 * fund, stored or in the same file, is held as a jump and not stored. Rows are checked oldest first
 * from the stored price before them, or newest first from the one after them where there is no earlier
 * one to compare with.
 *
 * <p>A row is ignored if the owner turned its value down for its key, by replacing it, by rejecting
 * it as a jump, or by rejecting it in a conflict that has since got a price, unless it is the stored
 * value again.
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
    /** Rows whose price is too far from the fund's earlier one. */
    final List<NavRow> jumps = new ArrayList<>();
    /** The key of each zero row that is skipped. */
    final List<NavKey> skippedZeros = new ArrayList<>();

    private static final StoredAround NOTHING_AROUND = new StoredAround(null, null, null, null);

    private final Map<NavKey, BigDecimal> stored;

    private NavSorting(Map<NavKey, BigDecimal> stored) {
        this.stored = stored;
    }

    int heldCount() {
        return held.size() + conflicting.size() + jumps.size();
    }

    /**
     * @param stored the stored NAVs for the file's keys
     * @param recordedConflicts the file's keys that already have a recorded conflict
     * @param turnedDown the values the owner turned down, by key
     * @param firstStoredPrice the earliest stored real price date of each scheme with a zero row
     * @param rejectedJumps the values the owner rejected when held as jumps, by key
     * @param around what is stored on either side of the file's keys that are not stored
     */
    static NavSorting of(ParsedNavFile file, LocalDate today, Map<NavKey, BigDecimal> stored,
            Set<NavKey> recordedConflicts, Map<NavKey, Set<BigDecimal>> turnedDown,
            Map<Integer, LocalDate> firstStoredPrice, Map<NavKey, Set<BigDecimal>> rejectedJumps,
            Map<NavKey, StoredAround> around, JumpLimit limit) {
        NavSorting sorting = new NavSorting(stored);
        sorting.held.addAll(file.unreadable());
        List<NavRow> dated = new ArrayList<>();
        for (NavRow row : file.rows()) {
            if (row.date().isAfter(today)) {
                sorting.hold(row, HoldReason.FUTURE_DATE);
            } else if (!sorting.isTurnedDown(row, turnedDown) && !sorting.isRejectedJump(row, rejectedJumps)) {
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
        sorting.takeOutJumps(around, limit);
        return sorting;
    }

    // Without a stored price there is nothing the value lost to, so the row is judged as usual.
    private boolean isTurnedDown(NavRow row, Map<NavKey, Set<BigDecimal>> turnedDown) {
        NavKey key = NavKey.of(row);
        BigDecimal known = stored.get(key);
        return known != null && known.compareTo(row.nav()) != 0
                && turnedDown.getOrDefault(key, Set.of()).contains(row.nav());
    }

    // A rejected jump has no stored price to lose to, and must not be stored or asked about again.
    private boolean isRejectedJump(NavRow row, Map<NavKey, Set<BigDecimal>> rejectedJumps) {
        NavKey key = NavKey.of(row);
        BigDecimal known = stored.get(key);
        return (known == null || known.compareTo(row.nav()) != 0)
                && rejectedJumps.getOrDefault(key, Set.of()).contains(row.nav());
    }

    private void takeOutJumps(Map<NavKey, StoredAround> around, JumpLimit limit) {
        Set<NavKey> jumped = new HashSet<>();
        segments(around).forEach(rows -> jumped.addAll(jumps(rows, around, limit)));
        inserts.keySet().removeAll(jumped);
        accepted.removeIf(row -> {
            boolean jump = jumped.contains(NavKey.of(row));
            if (jump) {
                jumps.add(row);
            }
            return jump;
        });
    }

    // The rows to insert, split where the fund or its nearest earlier stored price changes; oldest first.
    private List<List<NavRow>> segments(Map<NavKey, StoredAround> around) {
        List<List<NavRow>> segments = new ArrayList<>();
        NavRow previous = null;
        for (NavRow row : inserts.values()) {
            if (previous == null || previous.schemeCode() != row.schemeCode()
                    || !Objects.equals(around(around, previous).earlier(), around(around, row).earlier())) {
                segments.add(new ArrayList<>());
            }
            segments.getLast().add(row);
            previous = row;
        }
        return segments;
    }

    private static StoredAround around(Map<NavKey, StoredAround> around, NavRow row) {
        return around.getOrDefault(NavKey.of(row), NOTHING_AROUND);
    }

    /**
     * Each price is measured from the last one accepted, starting at a stored price. A jump is not
     * what the next is measured from.
     */
    private static Set<NavKey> jumps(List<NavRow> rows, Map<NavKey, StoredAround> around, JumpLimit limit) {
        boolean backwards = isMeasuredFromLater(rows, around, limit);
        StoredAround start = around(around, backwards ? rows.getLast() : rows.getFirst());
        StoredAround.Price anchor = backwards ? start.later() : start.earlier();
        LocalDate lastSeen = null;
        Set<NavKey> jumped = new HashSet<>();
        for (NavRow row : backwards ? rows.reversed() : rows) {
            if (anchor != null) {
                StoredAround stored = around(around, row);
                LocalDate seen = nearest(row.date(), anchor.date(), lastSeen,
                        backwards ? stored.nextJump() : stored.lastJump());
                if (limit.isExceeded(anchor.nav(), anchor.date(), seen, row.nav(), row.date())) {
                    jumped.add(NavKey.of(row));
                    // The fund was seen on this date, though its price was not taken.
                    lastSeen = row.date();
                    continue;
                }
            }
            anchor = new StoredAround.Price(row.date(), row.nav());
            lastSeen = row.date();
        }
        return jumped;
    }

    /**
     * Whether the rows are checked newest first, from the stored price after them: older history is
     * loaded after newer, so there may be no earlier price to check against, or only one too old.
     */
    private static boolean isMeasuredFromLater(List<NavRow> rows, Map<NavKey, StoredAround> around,
            JumpLimit limit) {
        NavRow oldest = rows.getFirst();
        NavRow newest = rows.getLast();
        StoredAround before = around(around, oldest);
        StoredAround after = around(around, newest);
        if (after.later() == null) {
            return false;
        }
        if (before.earlier() == null) {
            return true;
        }
        return !limit.isInReach(nearest(oldest.date(), before.earlier().date(), before.lastJump()), oldest.date())
                && limit.isInReach(nearest(newest.date(), after.later().date(), after.nextJump()), newest.date());
    }

    /** The one of the dates that is closest to the day; nulls are passed over. */
    private static LocalDate nearest(LocalDate day, LocalDate... dates) {
        return Arrays.stream(dates)
                .filter(Objects::nonNull)
                .min(Comparator.comparingLong(date -> Math.abs(ChronoUnit.DAYS.between(date, day))))
                .orElse(null);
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
