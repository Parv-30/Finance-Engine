package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Stores a parsed NAV file in two parts, to fit a workflow step: {@link #prepare} only reads, and
 * the writes it returns run in the step's completion transaction.
 */
public class NavLoader {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final Comparator<HeldLine> HELD_ORDER =
            Comparator.<HeldLine, String>comparing(line -> line.reason().text()).thenComparing(HeldLine::rawLine);

    private final NavTables tables;
    private final Clock clock;
    private final ZoneId zone;
    private final NavChecks checks;

    /** @param zone decides which date is today */
    public NavLoader(JdbcTemplate jdbc, Clock clock, ZoneId zone, NavChecks checks) {
        this.tables = new NavTables(jdbc);
        this.clock = clock;
        this.zone = zone;
        this.checks = checks;
    }

    /** @throws PermanentStepException if the whole file is rejected */
    public NavLoad prepare(NavFile file, ParsedNavFile parsed) {
        return prepare(file, parsed, false, false);
    }

    /**
     * As {@link #prepare}, storing the prices of followed funds only. A file new to the store is
     * marked so that later loads of it do the same.
     *
     * @throws PermanentStepException if the whole file is rejected
     */
    public NavLoad prepareFollowedOnly(NavFile file, ParsedNavFile parsed) {
        return prepare(file, parsed, true, false);
    }

    /**
     * As {@link #prepareFollowedOnly}, storing the prices of {@link DirectGrowth} funds as well.
     *
     * @throws PermanentStepException if the whole file is rejected
     */
    public NavLoad prepareFollowedAndDirectGrowth(NavFile file, ParsedNavFile parsed) {
        return prepare(file, parsed, true, true);
    }

    private NavLoad prepare(NavFile file, ParsedNavFile parsed, boolean followedOnly, boolean directGrowthToo) {
        requireEnoughRows(parsed);
        Instant now = clock.instant();
        Set<NavKey> keys = parsed.rows().stream().map(NavKey::of).collect(Collectors.toSet());
        // Read before the prices, so that a correction made while sorting is noticed.
        long changes = tables.changeCount(keys);
        NavSorting sorting = sort(parsed, keys, LocalDate.ofInstant(now, zone));
        requireFewHeld(sorting.heldCount(), parsed.dataRows());
        keepWanted(followedOnly || tables.isFollowedOnly(file.sha256()),
                directGrowthToo || tables.isDirectGrowthToo(file.sha256()), sorting);

        LoadCounts counts = new LoadCounts(sorting.inserts.size(), sorting.heldCount(),
                sorting.skippedZeros.size());
        List<LocalDate> dates = sorting.inserts.keySet().stream().map(NavKey::date).sorted().toList();
        Collection<NavRow> schemes = newestPerScheme(sorting.accepted);
        List<HeldLine> held = sorting.held.stream().sorted(HELD_ORDER).toList();
        List<NavRow> conflicting = sorting.conflicting.stream().sorted(Comparator.comparing(NavRow::rawLine)).toList();
        Runnable writes = () -> {
            tables.lockHeld();
            requireStillAsSorted(sorting);
            if (tables.changeCount(keys) != changes) {
                throw new IllegalStateException("The owner corrected a price; load again");
            }
            tables.addFile(file, parsed.layout(), followedOnly, directGrowthToo);
            tables.addSchemes(schemes, parsed.layout());
            tables.addNavs(sorting.inserts.values(), file.sha256());
            tables.addHeld(held, file.sha256(), now);
            tables.addConflicts(conflicting, file.sha256(), now);
            resolveStoredSinceHeld(keys, now);
        };
        return new NavLoad(counts, dates.stream().findFirst(),
                dates.reversed().stream().findFirst(), writes);
    }

    // ACCEPTED with its time is the record: the owner cannot accept a row held for an unreadable NAV.
    private void resolveStoredSinceHeld(Set<NavKey> keys, Instant now) {
        List<HeldEntry> open = tables.openUnreadableNavs(keys);
        Set<NavKey> heldKeys = open.stream()
                .flatMap(entry -> NavParser.row(entry.layout(), entry.lineNumber(), entry.rawLine()).stream())
                .map(NavKey::of)
                .collect(Collectors.toSet());
        StoredSinceHeld.ids(open, tables.storedNavs(heldKeys))
                .forEach(id -> tables.resolve(id, Resolution.ACCEPTED, now));
    }

    // Only what is stored is narrowed: the checks are of the whole file.
    private void keepWanted(boolean followedOnly, boolean directGrowthToo, NavSorting sorting) {
        if (followedOnly) {
            Set<Integer> followed = tables.followedSchemes();
            Predicate<NavRow> unwanted = row -> !followed.contains(row.schemeCode())
                    && !(directGrowthToo && DirectGrowth.matches(row.category(), row.plan(), row.option()));
            sorting.inserts.values().removeIf(unwanted);
            sorting.accepted.removeIf(unwanted);
        }
    }

    private NavSorting sort(ParsedNavFile parsed, Set<NavKey> keys, LocalDate today) {
        Map<NavKey, BigDecimal> stored = tables.storedNavs(keys);
        Set<NavKey> recordedConflicts = tables.recordedConflicts(keys);
        Map<Integer, LocalDate> firstPrices = tables.firstPriceDates(parsed.rows().stream()
                .filter(row -> row.nav().signum() == 0)
                .map(NavRow::schemeCode)
                .collect(Collectors.toSet()));
        return NavSorting.of(parsed, today, stored, recordedConflicts, tables.turnedDown(keys), firstPrices);
    }

    private void requireStillAsSorted(NavSorting sorting) {
        Set<NavKey> unblocked = new HashSet<>(sorting.inserts.keySet());
        unblocked.addAll(sorting.skippedZeros);
        if (!tables.recordedConflicts(unblocked).isEmpty()) {
            throw new IllegalStateException("Another load recorded a conflicting price; load again");
        }
        Set<NavKey> unstored = sorting.conflicting.stream().map(NavKey::of).collect(Collectors.toSet());
        if (!tables.storedNavs(unstored).isEmpty()) {
            throw new IllegalStateException("Another load stored a price for a conflicting key; load again");
        }
    }

    private void requireEnoughRows(ParsedNavFile parsed) {
        int needed = parsed.layout() == NavLayout.LATEST ? Math.max(checks.minLatestRows(), 1) : 1;
        if (parsed.dataRows() < needed) {
            throw new PermanentStepException("The " + parsed.layout() + " NAV file has " + parsed.dataRows()
                    + " data rows and needs " + needed);
        }
    }

    private void requireFewHeld(int held, int dataRows) {
        BigDecimal allowed = checks.maxHeldPercent().multiply(BigDecimal.valueOf(dataRows));
        if (BigDecimal.valueOf(held).multiply(HUNDRED).compareTo(allowed) > 0) {
            throw new PermanentStepException(held + " of " + dataRows + " data rows would be held, over "
                    + checks.maxHeldPercent() + " percent");
        }
    }

    /** One row for each scheme, in key order: its latest, and the earlier line of two as late. */
    private static Collection<NavRow> newestPerScheme(List<NavRow> rows) {
        Map<Integer, NavRow> newest = new TreeMap<>();
        rows.forEach(row -> newest.merge(row.schemeCode(), row,
                (kept, next) -> next.date().isAfter(kept.date()) ? next : kept));
        return newest.values();
    }
}
