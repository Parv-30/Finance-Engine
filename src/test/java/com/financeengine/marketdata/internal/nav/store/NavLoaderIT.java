package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class NavLoaderIT {

    private static final String LATEST_HEADER = "Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date";
    private static final String HISTORY_HEADER = "Scheme Code;Scheme Name;Plan;Option;"
            + "ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;Net Asset Value;Date";

    // 23 December in India, but still 22 December in UTC.
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T20:00:00Z"), ZoneOffset.UTC);
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final NavChecks NO_LIMITS = new NavChecks(1, new BigDecimal("100"));

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private NavLoader loader;

    @BeforeEach
    void wire() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, NO_LIMITS);
    }

    @Test
    void storesNavsAndSchemesWithTheirFileAndLine() {
        NavLoad load = load("aa", NavLayout.HISTORY, fixture("history-nav-sample.txt"));

        // The only zero in the sample has no earlier price.
        assertThat(load.counts()).isEqualTo(new LoadCounts(5, 0, 1));
        assertThat(load.fromDate()).contains(LocalDate.of(2026, 12, 21));
        assertThat(load.toDate()).contains(LocalDate.of(2026, 12, 22));
        assertThat(navs()).containsExactly(
                "900001 2026-12-21 12.21 aa 7",
                "900001 2026-12-22 12.34 aa 8",
                "900002 2026-12-21 10.45 aa 9",
                "900002 2026-12-22 10.5 aa 10",
                "900005 2026-12-21 1000 aa 17");
        assertThat(schemes()).containsExactly(
                "900001 INF000TEST01 Sample Equity Fund Direct Plan Growth 2026-12-22",
                "900002 INF000TEST02 INF000TEST03 Sample Equity Fund Regular Plan IDCW 2026-12-22",
                "900005 Example Closed Fund 2026-12-21");
        assertThat(rows("select concat_ws(' ', sha256, source, url, path, size_bytes) from marketdata.nav_file"))
                .containsExactly("aa HISTORY http://localhost/aa data/nav/aa.gz 123");
        assertThat(held()).isEmpty();
    }

    @Test
    void readsMoneyBackAsTheSameBigDecimal() {
        load("aa", NavLayout.HISTORY, history("900001;1002.123456780900;21-Dec-2026"));

        assertThat(jdbc.queryForObject("select nav from marketdata.nav", BigDecimal.class))
                .isEqualTo(new BigDecimal("1002.123456780900"));
    }

    @Test
    void loadingTheSameFileTwiceChangesNothing() {
        String file = history(
                "900001;12.21;21-Dec-2026",
                "900001;0;22-Dec-2026",
                "900002;0;21-Dec-2026",
                "900003;1;21-Dec-2026",
                "900003;0;21-Dec-2026",
                "900004;5;21-Dec-2026",
                "900004;6;21-Dec-2026",
                "900005;junk;21-Dec-2026");
        NavLoad first = load("aa", NavLayout.HISTORY, file);
        List<String> before = everything();

        NavLoad second = load("aa", NavLayout.HISTORY, file);

        assertThat(first.counts()).isEqualTo(new LoadCounts(2, 5, 1));
        assertThat(second.counts()).isEqualTo(new LoadCounts(0, 5, 1));
        assertThat(second.fromDate()).isEmpty();
        assertThat(second.toDate()).isEmpty();
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void aDifferingValueIsHeldAndTheStoredOneKept() {
        load("aa", NavLayout.HISTORY, history("900001;10.5;21-Dec-2026"));

        NavLoad same = load("bb", NavLayout.HISTORY, history("900001;10.5000;21-Dec-2026"));
        NavLoad changed = load("cc", NavLayout.HISTORY, history("900001;10.6;21-Dec-2026"));

        assertThat(same.counts()).isEqualTo(new LoadCounts(0, 0, 0));
        assertThat(changed.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(navs()).containsExactly("900001 2026-12-21 10.5 aa 2");
        assertThat(held()).containsExactly(
                "cc 2 900001;Fund 900001;;;;;10.6;21-Dec-2026 differs from the stored NAV");
        assertThat(rows("select held_at::text from marketdata.nav_held where held_at = '2026-12-22T20:00:00Z'"))
                .hasSize(1);
    }

    @Test
    void holdsBothOfTwoDifferentPricesAndStoresNeither() {
        NavLoad load = load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 2, 0));
        assertThat(load.fromDate()).isEmpty();
        assertThat(navs()).isEmpty();
        assertThat(schemes()).isEmpty();
        assertThat(conflicts()).containsExactly("900001 2026-12-21 5", "900001 2026-12-21 6");
    }

    @Test
    void holdsEveryRowOfABlockedKeyRepeatsAndZerosIncluded() {
        NavLoad load = load("aa", NavLayout.HISTORY, history("900001;0;21-Dec-2026", "900001;5;21-Dec-2026",
                "900001;5.0;21-Dec-2026", "900001;6;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 4, 0));
        assertThat(navs()).isEmpty();
        assertThat(conflicts()).containsExactlyInAnyOrder(
                "900001 2026-12-21 0","900001 2026-12-21 5", "900001 2026-12-21 5.0", "900001 2026-12-21 6");
    }

    @Test
    void aLaterSinglePriceForABlockedKeyIsHeld() {
        load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));

        NavLoad load = load("bb", NavLayout.HISTORY, history("900001;7;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(navs()).isEmpty();
        assertThat(conflicts()).hasSize(3);
    }

    @Test
    void aZeroAloneForABlockedKeyIsHeldAsAConflict() {
        load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));

        NavLoad load = load("bb", NavLayout.HISTORY, history("900001;0;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(conflicts()).hasSize(3);
    }

    @Test
    void loadingEitherFileOfAConflictAgainAddsNoHeldRow() {
        String conflicting = history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026");
        String single = history("900001;7;21-Dec-2026");
        load("aa", NavLayout.HISTORY, conflicting);
        load("bb", NavLayout.HISTORY, single);
        List<String> held = held();

        assertThat(load("aa", NavLayout.HISTORY, conflicting).counts()).isEqualTo(new LoadCounts(0, 2, 0));
        assertThat(load("bb", NavLayout.HISTORY, single).counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(held()).isEqualTo(held).hasSize(3);
    }

    @Test
    void aBlockIsRecordedForEachDateEvenWhenLongLinesAreCutAlike() {
        String name = "n".repeat(600);
        load("aa", NavLayout.HISTORY, HISTORY_HEADER + "\n"
                + "900001;" + name + ";;;;;5;21-Dec-2026\n" + "900001;" + name + ";;;;;6;21-Dec-2026\n"
                + "900001;" + name + ";;;;;5;22-Dec-2026\n" + "900001;" + name + ";;;;;6;22-Dec-2026\n");

        NavLoad load = load("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026", "900001;5;22-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 2, 0));
        assertThat(navs()).isEmpty();
        assertThat(jdbc.queryForObject("select max(length(raw_line)) from marketdata.nav_held", Integer.class))
                .isEqualTo(500);
    }

    @Test
    void writesPreparedBeforeAConflictWasRecordedDoNotStoreTheBlockedPrice() {
        NavLoad stale = prepare("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));
        load("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));
        List<String> before = everything();

        assertThatThrownBy(() -> apply(stale)).isInstanceOf(IllegalStateException.class);
        assertThat(everything()).isEqualTo(before);
        assertThat(load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026")).counts())
                .isEqualTo(new LoadCounts(0, 1, 0));
    }

    @Test
    void writesPreparedForAConflictDoNothingOnceItsKeyHasAStoredPrice() {
        String conflicting = history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026");
        NavLoad stale = prepare("aa", NavLayout.HISTORY, conflicting);
        load("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));
        List<String> before = everything();

        assertThatThrownBy(() -> apply(stale)).isInstanceOf(IllegalStateException.class);
        assertThat(everything()).isEqualTo(before);
        assertThat(load("aa", NavLayout.HISTORY, conflicting).counts()).isEqualTo(new LoadCounts(0, 1, 0));
    }

    @Test
    void writesPreparedToSkipAZeroDoNothingOnceItsKeyIsBlocked() {
        String zero = history("900001;0;21-Dec-2026");
        NavLoad stale = prepare("aa", NavLayout.HISTORY, zero);
        load("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));
        List<String> before = everything();

        assertThatThrownBy(() -> apply(stale)).isInstanceOf(IllegalStateException.class);
        assertThat(everything()).isEqualTo(before);
        assertThat(load("aa", NavLayout.HISTORY, zero).counts()).isEqualTo(new LoadCounts(0, 1, 0));
    }

    @Test
    void writesWaitForAnUncommittedConflictAndThenDoNotStoreTheBlockedPrice() {
        NavLoad conflicting = prepare("aa", NavLayout.HISTORY,
                history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));
        NavLoad single = prepare("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));
        List<CompletableFuture<Void>> other = new ArrayList<>();

        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            conflicting.writes().run();
            other.add(CompletableFuture.runAsync(() -> apply(single)));
            awaitBlockedOrDone(other.getFirst());
        });

        assertThatThrownBy(() -> other.getFirst().join()).hasCauseInstanceOf(IllegalStateException.class);
        assertThat(navs()).isEmpty();
    }

    @Test
    void theOrderOfLinesMakesNoDifferenceToWhatIsStoredOrHeld() {
        List<String> lines = new ArrayList<>(List.of(
                "900001;5;21-Dec-2026", "900001;6;21-Dec-2026", "900001;0;21-Dec-2026",
                "900001;0;22-Dec-2026", "900002;10.5;21-Dec-2026", "900002;10.5000;21-Dec-2026",
                "900003;0;21-Dec-2026", "900003;7;21-Dec-2026", "900004;0;21-Dec-2026"));
        List<String> expected = outcome(lines);

        assertThat(expected).containsExactly(
                "900002 2026-12-21 10.5",
                "900003 2026-12-21 7",
                "900001 2026-12-21 0 conflicting prices for this scheme and date",
                "900001 2026-12-21 5 conflicting prices for this scheme and date",
                "900001 2026-12-21 6 conflicting prices for this scheme and date",
                "900003 2026-12-21 0 differs from the stored NAV",
                "900001 2026-12-22 0 zero NAV after a real price");
        Collections.reverse(lines);
        assertThat(outcome(lines)).isEqualTo(expected);
        for (int seed = 0; seed < 5; seed++) {
            Collections.shuffle(lines, new java.util.Random(seed));
            assertThat(outcome(lines)).isEqualTo(expected);
        }
    }

    @Test
    void identicalRepeatsAreStoredOnce() {
        NavLoad load = load("aa", NavLayout.HISTORY,
                history("900001;10.5;21-Dec-2026", "900001;10.5000;21-Dec-2026", "900001;10.5;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(1, 0, 0));
        assertThat(navs()).containsExactly("900001 2026-12-21 10.5 aa 2");
        assertThat(held()).isEmpty();
    }

    @Test
    void aStoredPriceIsKeptAndOnlyDifferingRowsAreHeld() {
        load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));

        NavLoad load = load("bb", NavLayout.HISTORY,
                history("900001;6;21-Dec-2026", "900001;5.0;21-Dec-2026", "900001;7;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 2, 0));
        assertThat(navs()).containsExactly("900001 2026-12-21 5 aa 2");
        assertThat(rows("select distinct reason from marketdata.nav_held"))
                .containsExactly("differs from the stored NAV");
        assertThat(conflicts()).isEmpty();
    }

    @Test
    void conflictingRowsCountTowardsTheHeldLimit() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(1, new BigDecimal("5")));
        List<String> rows = goodRows(19);
        rows.add("900000;5;21-Dec-2026");
        rows.add("900000;6;21-Dec-2026");

        assertThatThrownBy(() -> load("aa", NavLayout.HISTORY, history(rows)))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("held");
        assertThat(everything()).isEmpty();
    }

    @Test
    void aConflictingPriceStillCountsAgainstALaterZeroInTheSameFile() {
        NavLoad load = load("aa", NavLayout.HISTORY,
                history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026", "900001;0;22-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 3, 0));
        assertThat(rows("select reason from marketdata.nav_held where scheme_code is null"))
                .containsExactly("zero NAV after a real price");
    }

    @Test
    void holdsAZeroAfterTheEarlierOfTheStoredAndTheFilesFirstPrice() {
        load("aa", NavLayout.HISTORY, history("900001;5;22-Dec-2026", "900002;5;20-Dec-2026"));

        // For 900001 the file has the earlier price, for 900002 the database.
        NavLoad load = load("bb", NavLayout.HISTORY, history(
                "900001;5;20-Dec-2026", "900001;0;21-Dec-2026",
                "900002;5;22-Dec-2026", "900002;0;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(2, 2, 0));
    }

    @Test
    void loadingTheSameLatestFileTwiceChangesNothing() {
        String file = latestRows("900001;-;-;Fund;;;1;21-Dec-2026", "900002;-;-;Fund;;;2;21-Dec-2026",
                "900002;-;-;Fund;;;3;21-Dec-2026", "900003;-;-;Fund;;;junk;21-Dec-2026");
        assertThat(load("aa", NavLayout.LATEST, file).counts()).isEqualTo(new LoadCounts(1, 3, 0));
        List<String> before = everything();

        assertThat(load("aa", NavLayout.LATEST, file).counts()).isEqualTo(new LoadCounts(0, 3, 0));
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void holdsARowDatedInTheYearZeroAndLoadsTheRest() {
        NavLoad load = load("aa", NavLayout.HISTORY, history("900001;5;01-Jan-0000", "900002;5;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(1, 1, 0));
        assertThat(rows("select reason from marketdata.nav_held")).containsExactly("date does not parse");
    }

    @Test
    void holdsADateAfterTodayInTheGivenZone() {
        NavLoad load = load("aa", NavLayout.HISTORY,
                history("900001;1;23-Dec-2026", "900001;2;24-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(1, 1, 0));
        assertThat(rows("select reason from marketdata.nav_held")).containsExactly("date is after today");
    }

    @Test
    void storesUnreadableRowsAsHeld() {
        NavLoad load = load("aa", NavLayout.HISTORY, history("900001;N.A.;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(rows("select reason from marketdata.nav_held"))
                .containsExactly("NAV is not a decimal of zero or more");
        assertThat(schemes()).isEmpty();
    }

    @Test
    void cutsAVeryLongHeldLineSoThatItCanBeIndexed() {
        load("aa", NavLayout.HISTORY, HISTORY_HEADER + "\n;" + noise(20_000) + "\n");

        assertThat(jdbc.queryForObject("select length(raw_line) from marketdata.nav_held", Integer.class))
                .isEqualTo(500);
    }

    @Test
    void skipsAZeroForASchemeWithNoEarlierPrice() {
        load("aa", NavLayout.HISTORY, history("900001;5;22-Dec-2026"));

        // A stored later price and a later price in the same file do not count.
        NavLoad load = load("bb", NavLayout.HISTORY,
                history("900001;0;21-Dec-2026", "900002;0.0000;21-Dec-2026", "900002;5;22-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(1, 0, 2));
        assertThat(held()).isEmpty();
        assertThat(navs()).hasSize(2);
    }

    @Test
    void aSkippedSchemeLeavesNoTrace() {
        load("aa", NavLayout.HISTORY, history("900001;0;21-Dec-2026"));

        assertThat(navs()).isEmpty();
        assertThat(schemes()).isEmpty();
        assertThat(held()).isEmpty();
    }

    @Test
    void holdsAZeroAfterAStoredPrice() {
        load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));

        NavLoad load = load("bb", NavLayout.HISTORY, history("900001;0;22-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(rows("select reason from marketdata.nav_held")).containsExactly("zero NAV after a real price");
        assertThat(navs()).hasSize(1);
    }

    @Test
    void holdsAZeroAfterAPriceEitherSideOfItInTheSameFile() {
        NavLoad load = load("aa", NavLayout.HISTORY, history(
                "900001;5;21-Dec-2026", "900001;0;22-Dec-2026",
                "900002;0;22-Dec-2026", "900002;5;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(2, 2, 0));
    }

    @Test
    void aPriceDatedAfterTodayIsNotAPrice() {
        NavLoad load = load("aa", NavLayout.HISTORY,
                history("900001;5;24-Dec-2026", "900001;0;24-Dec-2026", "900001;0;23-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 2, 1));
    }

    @Test
    void holdsAZeroForADateWithAStoredPriceAndKeepsThePrice() {
        load("aa", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));

        NavLoad load = load("bb", NavLayout.HISTORY, history("900001;0;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(rows("select reason from marketdata.nav_held")).containsExactly("differs from the stored NAV");
        assertThat(navs()).containsExactly("900001 2026-12-21 5 aa 2");
    }

    @Test
    void holdsAZeroForADatePricedElsewhereInTheSameFileInEitherOrder() {
        NavLoad load = load("aa", NavLayout.HISTORY, history(
                "900001;5;21-Dec-2026", "900001;0;21-Dec-2026",
                "900002;0;21-Dec-2026", "900002;5;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(2, 2, 0));
        assertThat(navs()).hasSize(2);
    }

    @Test
    void aZeroSkippedBeforeAnEarlierPriceWasStoredIsHeldWhenLoadedAgain() {
        String zero = history("900001;0;22-Dec-2026");
        assertThat(load("aa", NavLayout.HISTORY, zero).counts()).isEqualTo(new LoadCounts(0, 0, 1));
        load("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));

        assertThat(load("aa", NavLayout.HISTORY, zero).counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(held()).hasSize(1);
    }

    @Test
    void skippedRowsDoNotCountTowardsTheHeldLimit() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(1, new BigDecimal("5")));
        List<String> rows = goodRows(1);
        rows.addAll(IntStream.range(0, 50).mapToObj(i -> (800_000 + i) + ";0;21-Dec-2026").toList());

        assertThat(load("aa", NavLayout.HISTORY, history(rows)).counts()).isEqualTo(new LoadCounts(1, 0, 50));
    }

    @Test
    void acceptsExactlyTheHeldLimit() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(1, new BigDecimal("5")));
        List<String> rows = goodRows(19);
        rows.add("900000;junk;21-Dec-2026");

        assertThat(load("aa", NavLayout.HISTORY, history(rows)).counts()).isEqualTo(new LoadCounts(19, 1, 0));
    }

    @Test
    void rejectsTheWholeFileAboveTheHeldLimit() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(1, new BigDecimal("5")));
        List<String> rows = goodRows(18);
        rows.add("900000;junk;21-Dec-2026");

        assertThatThrownBy(() -> load("aa", NavLayout.HISTORY, history(rows)))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("held");
        assertThat(everything()).isEmpty();
    }

    @Test
    void rejectsALatestFileWithTooFewDataRows() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(10_000, new BigDecimal("5")));

        assertThatThrownBy(() -> load("aa", NavLayout.LATEST, latest(9_999)))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("data rows");
        assertThat(everything()).isEmpty();
    }

    /** Also covers more rows than one batch. */
    @Test
    void loadsALatestFileWithEnoughDataRows() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(10_000, new BigDecimal("5")));

        assertThat(load("aa", NavLayout.LATEST, latest(10_000)).counts()).isEqualTo(new LoadCounts(10_000, 0, 0));
        assertThat(jdbc.queryForObject("select count(*) from marketdata.nav", Integer.class)).isEqualTo(10_000);
    }

    @Test
    void theLatestRowMinimumDoesNotApplyToHistoryButAnEmptyHistoryFileIsRejected() {
        loader = new NavLoader(jdbc, CLOCK, INDIA, new NavChecks(10_000, new BigDecimal("5")));

        assertThat(load("aa", NavLayout.HISTORY, history("900001;1;21-Dec-2026")).counts().inserted()).isOne();
        assertThatThrownBy(() -> load("bb", NavLayout.HISTORY, HISTORY_HEADER + "\n\n"))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("data rows");
    }

    @Test
    void schemeDetailsAreReplacedOnlyByALatestRowAtLeastAsNew() {
        load("aa", NavLayout.LATEST, latestRows("900001;-;-;First;;;1;21-Dec-2026"));

        load("bb", NavLayout.LATEST, latestRows("900001;INF000TEST01;-;Older;;;1;20-Dec-2026"));
        load("cc", NavLayout.HISTORY, history("900001;3;22-Dec-2026"));
        assertThat(schemes()).containsExactly("900001 First 2026-12-21");

        load("dd", NavLayout.LATEST, latestRows("900001;INF000TEST01;-;Newer;Direct;;1;21-Dec-2026"));
        assertThat(schemes()).containsExactly("900001 INF000TEST01 Newer Direct 2026-12-21");
    }

    @Test
    void aHeldRowDoesNotChangeSchemeDetails() {
        load("aa", NavLayout.LATEST, latestRows("900001;-;-;First;;;1;21-Dec-2026"));

        load("bb", NavLayout.LATEST, latestRows("900001;-;-;Changed;;;2;21-Dec-2026"));

        assertThat(schemes()).containsExactly("900001 First 2026-12-21");
    }

    @Test
    void preparingWritesNothing() {
        NavLoad load = prepare("aa", NavLayout.HISTORY, history("900001;1;21-Dec-2026", "900001;junk;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(1, 1, 0));
        assertThat(everything()).isEmpty();
    }

    @Test
    void writesFailWhenAnotherLoadStoredARowInBetween() {
        NavLoad load = prepare("aa", NavLayout.HISTORY, history("900001;1;21-Dec-2026"));
        load("bb", NavLayout.HISTORY, history("900001;2;21-Dec-2026"));
        List<String> before = everything();

        assertThatThrownBy(() -> apply(load)).isInstanceOf(IllegalStateException.class);
        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void recordsTheFundAndDateThatAnUnreadableOrZeroRowLeavesWithoutAPrice() {
        load("aa", NavLayout.HISTORY, history("900001;5;18-Dec-2026"));

        load("bb", NavLayout.HISTORY, history("900001;N.A.;21-Dec-2026", "900001;0;22-Dec-2026",
                "junk;1;21-Dec-2026", "900001;1;24-Dec-2026", "900001;6;18-Dec-2026"));

        assertThat(gaps()).containsExactly("900001 2026-12-21", "900001 2026-12-22");
        assertThat(conflicts()).isEmpty();
        assertThat(rows("select reason from marketdata.nav_held where scheme_code is not null")).isEmpty();
    }

    @Test
    void aGapDoesNotStopALaterPriceFromBeingStored() {
        load("aa", NavLayout.HISTORY, history("900001;N.A.;21-Dec-2026"));

        NavLoad load = load("bb", NavLayout.HISTORY, history("900001;5;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(1, 0, 0));
    }

    @Test
    void aGapIsRecordedForEachDateEvenWhenLongLinesAreCutAlike() {
        String name = "n".repeat(600);
        load("aa", NavLayout.HISTORY, HISTORY_HEADER + "\n"
                + "900001;" + name + ";;;;;x;21-Dec-2026\n" + "900001;" + name + ";;;;;x;22-Dec-2026\n");

        assertThat(gaps()).containsExactly("900001 2026-12-21", "900001 2026-12-22");
        assertThat(jdbc.queryForObject("select max(length(raw_line)) from marketdata.nav_held", Integer.class))
                .isEqualTo(500);
    }

    private List<String> gaps() {
        return rows("""
                select concat_ws(' ', gap_scheme_code, gap_date) from marketdata.nav_held
                where gap_scheme_code is not null
                order by gap_scheme_code, gap_date
                """);
    }

    /** Loads the lines into empty tables: stored prices, then held rows as scheme, date, NAV and reason. */
    private List<String> outcome(List<String> lines) {
        jdbc.execute("truncate marketdata.nav, marketdata.nav_change, marketdata.nav_held, marketdata.nav_scheme, marketdata.nav_file");
        load("aa", NavLayout.HISTORY, history(lines));
        List<String> outcome = new ArrayList<>(rows("""
                select concat_ws(' ', scheme_code, nav_date, trim_scale(nav))
                from marketdata.nav order by scheme_code, nav_date
                """));
        outcome.addAll(rows("""
                select concat_ws(' ', split_part(raw_line, ';', 1),
                        to_date(split_part(raw_line, ';', 8), 'DD-Mon-YYYY'), split_part(raw_line, ';', 7), reason)
                from marketdata.nav_held order by reason, raw_line
                """));
        return outcome;
    }

    /** Returns once another transaction waits for the held table, or has finished without waiting. */
    private void awaitBlockedOrDone(CompletableFuture<Void> other) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!other.isDone() && jdbc.queryForObject("""
                select count(*) from pg_locks
                where not granted and relation = 'marketdata.nav_held'::regclass
                """, Integer.class) == 0) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
    }

    /** Scheme, date and NAV of each held row that records a conflict. */
    private List<String> conflicts() {
        return rows("""
                select concat_ws(' ', scheme_code, nav_date, split_part(raw_line, ';', 7))
                from marketdata.nav_held
                where reason = 'conflicting prices for this scheme and date'
                order by scheme_code, nav_date, raw_line
                """);
    }

    @Test
    void aLoadResolvesARowHeldAsUnreadableOnceItsPriceIsStored() {
        holdAsUnreadable("900001;16.;21-Dec-2026", "900002;.1701;21-Dec-2026");

        load("aa", NavLayout.HISTORY, history("900001;16.;21-Dec-2026", "900002;.1701;21-Dec-2026"));

        assertThat(navs()).containsExactly("900001 2026-12-21 16 aa 2", "900002 2026-12-21 0.1701 aa 3");
        assertThat(resolutions()).containsExactly(
                "900001 ACCEPTED 2026-12-22 20:00", "900002 ACCEPTED 2026-12-22 20:00");
    }

    @Test
    void aRowHeldAsUnreadableStaysOpenWhileTheStoredPriceDiffers() {
        load("aa", NavLayout.HISTORY, history("900001;17;21-Dec-2026"));
        holdAsUnreadable("900001;16.;21-Dec-2026");

        load("bb", NavLayout.HISTORY, history("900001;16.;21-Dec-2026"));

        assertThat(navs()).containsExactly("900001 2026-12-21 17 aa 2");
        // The new load holds the line a second time, as differing. A price is stored, so that row names no gap.
        assertThat(rows("""
                select concat_ws(' | ', reason, gap_scheme_code, coalesce(resolution, 'open'))
                from marketdata.nav_held order by id
                """)).containsExactly(
                "NAV is not a decimal of zero or more | 900001 | open",
                "differs from the stored NAV | open");
    }

    @Test
    void aRowHeldForAnotherReasonOrAlreadyDecidedIsLeftAsItIs() {
        holdAsUnreadable("900001;16.;21-Dec-2026");
        jdbc.update("update marketdata.nav_held set resolution = 'REJECTED', resolved_at = '2026-12-01T00:00:00Z'");
        holdAsUnreadable("900002;16.;21-Dec-2026");
        jdbc.update("update marketdata.nav_held set reason = 'date does not parse' where resolution is null");

        load("aa", NavLayout.HISTORY, history("900001;16.;21-Dec-2026", "900002;16.;21-Dec-2026"));

        assertThat(resolutions()).containsExactly("900001 REJECTED 2026-12-01 00:00", "900002 open");
    }

    /** As a load by the earlier parser left them. */
    private void holdAsUnreadable(String... rows) {
        load("old", NavLayout.HISTORY, history("999999;1;20-Dec-2026"));
        for (String line : history(rows).lines().skip(1).toList()) {
            String[] fields = line.split(";");
            jdbc.update("""
                    insert into marketdata.nav_held
                        (file_sha256, line_number, raw_line, reason, held_at, gap_scheme_code, gap_date)
                    values ('old', 2, ?, 'NAV is not a decimal of zero or more', '2026-12-01T00:00:00Z', ?, ?)
                    """, line, Integer.parseInt(fields[0]), LocalDate.of(2026, 12, 21));
        }
        jdbc.update("delete from marketdata.nav where scheme_code = 999999");
    }

    private List<String> resolutions() {
        return rows("""
                select gap_scheme_code || ' ' || coalesce(resolution || ' '
                    || to_char(resolved_at at time zone 'UTC', 'YYYY-MM-DD HH24:MI'), 'open')
                from marketdata.nav_held order by gap_scheme_code, id
                """);
    }

    private NavLoad load(String sha256, NavLayout layout, String text) {
        NavLoad load = prepare(sha256, layout, text);
        apply(load);
        return load;
    }

    @Test
    void aLatestFileStoresEachSchemesCategory() {
        load("aa", NavLayout.LATEST, latestRows(
                "900001;-;-;Fund;;;1;21-Dec-2026",
                "Open Ended Schemes(Equity Scheme - Large Cap Fund)",
                "Sample Mutual Fund",
                "900002;-;-;Fund;;;1;21-Dec-2026"));

        assertThat(categories()).containsExactly(
                "900001 none", "900002 Open Ended Schemes(Equity Scheme - Large Cap Fund)");
    }

    @Test
    void aNewerLatestFileReplacesACategory() {
        load("aa", NavLayout.LATEST, categorised("Old", "21-Dec-2026"));
        load("bb", NavLayout.LATEST, categorised("New", "22-Dec-2026"));

        assertThat(categories()).containsExactly("900001 Open Ended Schemes(New)");
    }

    @Test
    void aNullOrAHistoryLoadNeverRemovesACategory() {
        load("aa", NavLayout.LATEST, categorised("Kept", "20-Dec-2026"));

        load("bb", NavLayout.LATEST, latestRows("900001;-;-;Fund;;;1;21-Dec-2026"));
        load("cc", NavLayout.HISTORY, history("900001;1;22-Dec-2026"));
        load("dd", NavLayout.HISTORY, history("900001;1;19-Dec-2026").replace("\n900001",
                "\nOpen Ended Schemes ( Other )\n900001"));

        assertThat(categories()).containsExactly("900001 Open Ended Schemes(Kept)");
    }

    @Test
    void aHistoryFileSetsNoCategory() {
        load("aa", NavLayout.HISTORY, fixture("history-nav-sample.txt"));

        assertThat(categories()).containsExactly("900001 none", "900002 none", "900005 none");
    }

    // As after V6: the schemes are stored without a category and the files are loaded again.
    @Test
    void reloadingAStoredLatestFileFillsAMissingCategory() {
        load("aa", NavLayout.LATEST, categorised("Filled", "20-Dec-2026"));
        load("bb", NavLayout.HISTORY, history("900001;1;21-Dec-2026"));
        jdbc.update("update marketdata.nav_scheme set category = null, latest_nav_date = '2026-12-22'");

        load("aa", NavLayout.LATEST, categorised("Filled", "20-Dec-2026"));

        assertThat(categories()).containsExactly("900001 Open Ended Schemes(Filled)");
    }

    @Test
    void anOlderLatestFileDoesNotReplaceACategory() {
        load("aa", NavLayout.LATEST, categorised("Newer", "22-Dec-2026"));
        load("bb", NavLayout.LATEST, categorised("Older", "21-Dec-2026"));

        assertThat(categories()).containsExactly("900001 Open Ended Schemes(Newer)");
    }

    private static String categorised(String heading, String date) {
        return latestRows("Open Ended Schemes(" + heading + ")", "900001;-;-;Fund;;;1;" + date);
    }

    private List<String> categories() {
        return rows("""
                select scheme_code || ' ' || coalesce(category, 'none')
                from marketdata.nav_scheme order by scheme_code
                """);
    }

    private NavLoad prepare(String sha256, NavLayout layout, String text) {
        NavFile file = new NavFile(sha256, "http://localhost/" + sha256, "data/nav/" + sha256 + ".gz", 123,
                CLOCK.instant());
        try {
            return loader.prepare(file, NavParser.parse(layout, new StringReader(text)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** As the engine does, in one transaction. */
    private void apply(NavLoad load) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> load.writes().run());
    }

    /** Short rows: scheme code, NAV, date. */
    private static String history(String... rows) {
        return history(List.of(rows));
    }

    private static String history(List<String> rows) {
        return HISTORY_HEADER + "\n" + rows.stream().map(row -> {
            String[] fields = row.split(";");
            return String.join(";", fields[0], "Fund " + fields[0], "", "", "", "", fields[1], fields[2]);
        }).collect(Collectors.joining("\n")) + "\n";
    }

    private static List<String> goodRows(int count) {
        return new ArrayList<>(IntStream.rangeClosed(1, count).mapToObj(i -> i + ";1;21-Dec-2026").toList());
    }

    private static String latestRows(String... rows) {
        return LATEST_HEADER + "\n" + String.join("\n", rows) + "\n";
    }

    private static String latest(int count) {
        return latestRows(IntStream.rangeClosed(1, count)
                .mapToObj(i -> i + ";-;-;Fund;;;1.5;21-Dec-2026")
                .toArray(String[]::new));
    }

    /** Text that does not compress, as a long index entry would otherwise shrink to fit. */
    private static String noise(int length) {
        return new java.util.Random(1).ints(length, 'a', 'z' + 1)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static String fixture(String name) {
        try {
            return Files.readString(Path.of("src/test/resources/marketdata/nav", name), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private List<String> rows(String query) {
        return jdbc.queryForList(query, String.class);
    }

    private List<String> navs() {
        return rows("""
                select concat_ws(' ', scheme_code, nav_date, nav, file_sha256, line_number)
                from marketdata.nav order by scheme_code, nav_date
                """);
    }

    private List<String> schemes() {
        return rows("""
                select concat_ws(' ', scheme_code, isin_growth, isin_reinvestment, name, plan, option_name,
                        latest_nav_date)
                from marketdata.nav_scheme order by scheme_code
                """);
    }

    private List<String> held() {
        return rows("""
                select concat_ws(' ', file_sha256, line_number, raw_line, reason)
                from marketdata.nav_held order by reason, raw_line
                """);
    }

    private List<String> everything() {
        List<String> all = new ArrayList<>(navs());
        all.addAll(schemes());
        all.addAll(held());
        all.addAll(rows("select concat_ws(' ', sha256, source, fetched_at) from marketdata.nav_file order by 1"));
        return all;
    }
}
