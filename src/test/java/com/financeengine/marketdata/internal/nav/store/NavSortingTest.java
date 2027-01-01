package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class NavSortingTest {

    private static final int SCHEME = 900001;
    private static final LocalDate START = LocalDate.of(2026, 1, 1);

    private final Map<NavKey, BigDecimal> stored = new HashMap<>();
    private final Map<NavKey, StoredAround> around = new HashMap<>();
    private final Map<NavKey, Set<BigDecimal>> rejected = new HashMap<>();

    @Test
    void aHundredThenTenThousandIsHeldAndNotStored() {
        NavSorting sorting = sort(row("100", 1), row("10000", 2));

        assertThat(inserted(sorting)).containsExactly("100");
        assertThat(jumped(sorting)).containsExactly("10000");
        assertThat(sorting.accepted).extracting(NavRow::nav).containsExactly(new BigDecimal("100"));
        assertThat(sorting.heldCount()).isEqualTo(1);
    }

    @Test
    void aPriceIsComparedWithTheStoredOne() {
        storedBefore(2, "100", 1);

        assertThat(jumped(sort(row("10000", 2)))).containsExactly("10000");
    }

    // A move of exactly the limit passes; up to a week apart it is 25 percent, beyond it 50.
    @ParameterizedTest
    @CsvSource({
        "100,    125,    2,  false",
        "100,    125.01, 2,  true",
        "100,    75,     2,  false",
        "100,    74.99,  2,  true",
        "100,    85,     2,  false",
        "100,    125.01, 8,  true",
        "100,    150,    9,  false",
        "100,    150.01, 9,  true",
        "100,    50,     31, false",
        "100,    49.99,  31, true",
        "100,    10000,  32, false",
        "0.0100, 0.0200, 2,  false",
        "0.0100, 0.0201, 2,  true"})
    void theLimitAllowsMoreOverALongerGapAndEndsAfterThirtyDays(String before, String after, int day,
            boolean held) {
        NavSorting sorting = sort(row(before, 1), row(after, day));

        assertThat(sorting.jumps).hasSize(held ? 1 : 0);
        assertThat(sorting.inserts).hasSize(held ? 1 : 2);
    }

    @Test
    void aSchemeWithNoEarlierPriceIsAccepted() {
        assertThat(inserted(sort(row("10000", 1)))).containsExactly("10000");
    }

    @Test
    void oneSchemeIsNotComparedWithAnother() {
        assertThat(sort(row("100", 1), row(SCHEME + 1, "10000", 2)).jumps).isEmpty();
    }

    @Test
    void oneBadPriceDoesNotMakeTheLaterOnesLookLikeJumps() {
        NavSorting sorting = sort(row("100", 1), row("10000", 2), row("101", 3), row("102", 4));

        assertThat(inserted(sorting)).containsExactly("100", "101", "102");
        assertThat(jumped(sorting)).containsExactly("10000");
    }

    @Test
    void aNewLevelThatPersistsStaysHeldEvenAfterThirtyDays() {
        List<NavRow> rows = new ArrayList<>(List.of(row("100", 1)));
        for (int day = 2; day <= 45; day += 2) {
            rows.add(row("10000." + day, day));
        }

        assertThat(sort(rows.toArray(NavRow[]::new)).jumps).hasSize(22);
    }

    // As after the owner accepted the first day of a new level.
    @Test
    void onceOneRowOfANewLevelIsStoredTheRestFollowIt() {
        stored.put(key(2), new BigDecimal("10000"));
        storedBefore(3, "10000", 2);

        NavSorting sorting = sort(row("100", 1), row("10000", 2), row("10001", 3), row("10002", 4));

        assertThat(inserted(sorting)).containsExactly("100", "10001", "10002");
        assertThat(sorting.jumps).isEmpty();
    }

    @Test
    void aStoredPriceLaterThanTheFilesOwnIsTheOneComparedWith() {
        stored.put(key(1), new BigDecimal("100"));
        around.put(key(3), new StoredAround(price(2, "200"), null, null, null));

        assertThat(sort(row("100", 1), row("201", 3)).jumps).isEmpty();
    }

    // The accepted price is 60 days old, but the level was held as recently as 10 days ago.
    @Test
    void anEarlierHeldJumpKeepsAnOldPriceInUse() {
        around.put(key(61), new StoredAround(price(1, "100"), null, date(51), null));

        assertThat(jumped(sort(row("10000", 61)))).containsExactly("10000");
    }

    @Test
    void aRejectedPriceIsNeitherStoredNorHeldAgain() {
        storedBefore(2, "100", 1);
        rejected.put(key(2), Set.of(new BigDecimal("10000")));

        NavSorting sorting = sort(row("10000", 2));

        assertThat(sorting.inserts).isEmpty();
        assertThat(sorting.heldCount()).isZero();
    }

    @Test
    void aRejectedPriceIsIgnoredOnceACorrectOneIsStored() {
        stored.put(key(2), new BigDecimal("101"));
        rejected.put(key(2), Set.of(new BigDecimal("10000")));

        assertThat(sort(row("10000", 2)).heldCount()).isZero();
    }

    @Test
    void theOrderOfRowsMakesNoDifference() {
        List<NavRow> rows = Arrays.asList(row("100", 1), row("10000", 2), row("101", 3), row("10000", 4),
                row("102", 20));
        Collections.reverse(rows);

        NavSorting sorting = sort(rows.toArray(NavRow[]::new));

        assertThat(inserted(sorting)).containsExactly("100", "101", "102");
        assertThat(sorting.jumps).hasSize(2);
    }

    // A backfill loads each older range after the newer ones.
    @Test
    void aBadOldestPriceOfAnOlderRangeIsHeld() {
        storedAfter(40, "100", 10, 11, 12);

        NavSorting sorting = sort(row("10000", 10), row("100", 11), row("101", 12));

        assertThat(jumped(sorting)).containsExactly("10000");
        assertThat(inserted(sorting)).containsExactly("100", "101");
    }

    @Test
    void aWholeWrongOlderRangeIsHeld() {
        storedAfter(40, "100", 10, 11, 12);

        NavSorting sorting = sort(row("10000", 10), row("10001", 11), row("10002", 12));

        assertThat(sorting.inserts).isEmpty();
        assertThat(sorting.jumps).hasSize(3);
    }

    // The range before a wrong one is more than 30 days from the stored price, but not from what was held.
    @Test
    void theRangeBeforeAHeldOneIsStillComparedWithTheStoredPrice() {
        around.put(key(10), new StoredAround(null, price(70, "100"), null, date(39)));

        assertThat(jumped(sort(row("10000", 10)))).containsExactly("10000");
    }

    @Test
    void anOlderRangeFarFromTheStoredPriceStartsFromItsNewestRow() {
        storedAfter(100, "100", 10, 11, 12);

        assertThat(jumped(sort(row("10000", 10), row("100", 11), row("101", 12)))).containsExactly("10000");
    }

    // The earlier price is too old to compare with, so the later one is what there is.
    @Test
    void aRangeAfterAnOldPriceIsComparedWithTheLaterOne() {
        around.put(key(50), new StoredAround(price(1, "100"), price(52, "100"), null, null));
        around.put(key(51), new StoredAround(price(1, "100"), price(52, "100"), null, null));

        NavSorting sorting = sort(row("10000", 50), row("100", 51));

        assertThat(jumped(sorting)).containsExactly("10000");
        assertThat(inserted(sorting)).containsExactly("100");
    }

    // As a split would look: the earlier price is near, so the later level does not count against a row.
    @Test
    void aNearEarlierPriceIsTheOneComparedWith() {
        around.put(key(2), new StoredAround(price(1, "100"), price(3, "10"), null, null));

        assertThat(sort(row("100", 2)).jumps).isEmpty();
    }

    @Test
    void aLatestFileIsCheckedAgainstALaterStoredPriceToo() {
        storedAfter(12, "100", 10);

        NavSorting sorting = NavSorting.of(new ParsedNavFile(NavLayout.LATEST, List.of(row("10000", 10)),
                        List.of()), LocalDate.of(2026, 12, 23), stored, Set.of(), Map.of(), Map.of(), rejected,
                around, new JumpLimit(new BigDecimal("25"), 30));

        assertThat(jumped(sorting)).containsExactly("10000");
    }

    private NavSorting sort(NavRow... rows) {
        return NavSorting.of(new ParsedNavFile(NavLayout.HISTORY, List.of(rows), List.of()),
                LocalDate.of(2026, 12, 23), stored, Set.of(), Map.of(), Map.of(), rejected, around,
                new JumpLimit(new BigDecimal("25"), 30));
    }

    private void storedBefore(int day, String nav, int storedDay) {
        around.put(key(day), new StoredAround(price(storedDay, nav), null, null, null));
    }

    /** The stored price nearest after each of the days. */
    private void storedAfter(int storedDay, String nav, int... days) {
        for (int day : days) {
            around.put(key(day), new StoredAround(null, price(storedDay, nav), null, null));
        }
    }

    private static StoredAround.Price price(int day, String nav) {
        return new StoredAround.Price(date(day), new BigDecimal(nav));
    }

    private static LocalDate date(int day) {
        return START.plusDays(day - 1);
    }

    private static NavKey key(int day) {
        return new NavKey(SCHEME, date(day));
    }

    private static List<String> inserted(NavSorting sorting) {
        return sorting.inserts.values().stream().map(row -> row.nav().toPlainString()).toList();
    }

    private static List<String> jumped(NavSorting sorting) {
        return sorting.jumps.stream().map(row -> row.nav().toPlainString()).toList();
    }

    private static NavRow row(String nav, int day) {
        return row(SCHEME, nav, day);
    }

    /** The day is counted from 1 January 2026. */
    private static NavRow row(int scheme, String nav, int day) {
        return new NavRow(day, scheme + ";" + day + ";" + nav, scheme, null, null, "Fund", null, null,
                new BigDecimal(nav), START.plusDays(day - 1));
    }
}
