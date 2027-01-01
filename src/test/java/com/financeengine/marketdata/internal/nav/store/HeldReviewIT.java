package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.marketdata.api.HeldReview;
import com.financeengine.marketdata.api.HeldRow;
import com.financeengine.marketdata.api.HeldRowNotAllowedException;
import com.financeengine.marketdata.api.HeldRowNotFoundException;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class HeldReviewIT {

    private static final String HISTORY_HEADER = "Scheme Code;Scheme Name;Plan;Option;"
            + "ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;Net Asset Value;Date";
    private static final String LATEST_HEADER = "Scheme Code;ISIN Div Payout/ ISIN Growth;"
            + "ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-23T05:00:00Z"), ZoneOffset.UTC);
    private static final LocalDate DAY = LocalDate.of(2026, 12, 21);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private HeldReview review;

    @Autowired
    private EventPublisher events;

    @Autowired
    private NavHistory history;

    private NavLoader loader;

    @BeforeEach
    void wire() {
        loader = new NavLoader(jdbc, CLOCK, ZoneId.of("Asia/Kolkata"), new NavChecks(1, new BigDecimal("100")));
    }

    @Test
    void acceptingADifferingRowReplacesThePriceAndRecordsAndPublishesIt() {
        load("aa", history("900001;10.5;21-Dec-2026"));
        load("bb", history("900001;10;20-Dec-2026", "900001;10.60;21-Dec-2026"));

        review.accept(idOf("10.60"));

        assertThat(navs()).containsExactly("900001 2026-12-20 10 bb 2", "900001 2026-12-21 10.60 bb 3");
        assertThat(changes()).containsExactly("900001 2026-12-21 10.5 10.60 " + idOf("10.60"));
        assertThat(decisions()).containsExactly("10.60 ACCEPTED");
        assertThat(published()).containsExactly("marketdata.nav-corrected 1 "
                + "{\"schemeCode\":900001,\"navDate\":\"2026-12-21\",\"oldNav\":\"10.5\",\"newNav\":\"10.60\"}");
    }

    @Test
    void acceptingAConflictRowStoresItAndRejectsTheOthers() {
        load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026", "900001;0;21-Dec-2026"));

        review.accept(idOf("6"));

        assertThat(navs()).containsExactly("900001 2026-12-21 6 aa 3");
        assertThat(history.scheme(900001)).isPresent();
        assertThat(changes()).containsExactly("900001 2026-12-21 6 " + idOf("6"));
        assertThat(decisions()).containsExactly("0 REJECTED", "5 REJECTED", "6 ACCEPTED");
        assertThat(published()).singleElement().asString().contains("\"oldNav\":null", "\"newNav\":\"6\"");
    }

    @Test
    void aLineOfTheLatestLayoutIsReadWithThatLayout() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", NavLayout.LATEST, LATEST_HEADER + "\n900001;-;-;Fund;;;11;21-Dec-2026\n");

        review.accept(idOf("11"));

        assertThat(navs()).containsExactly("900001 2026-12-21 11 bb 2");
    }

    @Test
    void aRejectedConflictLeavesNoPriceAndOneRowCanStillBeAccepted() {
        load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));

        review.reject(idOf("5"));
        review.reject(idOf("6"));

        assertThat(navs()).isEmpty();
        assertThat(changes()).isEmpty();
        assertThat(published()).isEmpty();
        assertThat(review.rows(50)).extracting(HeldRow::resolution, HeldRow::acceptable)
                .containsOnly(org.assertj.core.groups.Tuple.tuple(Resolution.REJECTED, true));

        review.accept(idOf("5"));

        assertThat(navs()).containsExactly("900001 2026-12-21 5 aa 2");
        assertThat(decisions()).containsExactly("5 ACCEPTED", "6 REJECTED");
    }

    // The prices stored before the held line: 7 on 20 December and 8 on 21 December.
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "WRONG_FIELD_COUNT  | 900001;Fund;;;;9;21-Dec-2026",
            "BAD_SCHEME_CODE    | x;Fund;;;;;9;21-Dec-2026",
            "BAD_NAV            | 900001;Fund;;;;;N.A.;21-Dec-2026",
            "BAD_DATE           | 900001;Fund;;;;;9;31-Feb-2026",
            "FUTURE_DATE        | 900001;Fund;;;;;9;24-Dec-2026",
            "ZERO_AFTER_PRICE   | 900001;Fund;;;;;0;21-Dec-2026",
            // A zero on the date of the first price differs from it.
            "DIFFERS_FROM_STORED| 900001;Fund;;;;;0;20-Dec-2026"})
    void aRowThatGivesNoPriceIsRefusedAndCanOnlyBeRejected(HoldReason reason, String line) {
        load("aa", history("900001;7;20-Dec-2026", "900001;8;21-Dec-2026"));
        load("bb", HISTORY_HEADER + "\n" + line + "\n");
        long id = review.rows(50).getFirst().id();
        List<String> before = navs();

        assertThat(review.rows(50)).singleElement()
                .satisfies(row -> assertThat(row.reason()).isEqualTo(reason.text()))
                .satisfies(row -> assertThat(row.acceptable()).isFalse());
        assertThatThrownBy(() -> review.accept(id)).isInstanceOf(HeldRowNotAllowedException.class);
        assertThat(review.rows(50).getFirst().resolution()).isNull();

        review.reject(id);

        assertThat(review.rows(50).getFirst().resolution()).isEqualTo(Resolution.REJECTED);
        assertThatThrownBy(() -> review.accept(id)).isInstanceOf(HeldRowNotAllowedException.class);
        assertThat(navs()).isEqualTo(before);
        assertThat(changes()).isEmpty();
        assertThat(published()).isEmpty();
    }

    @Test
    void aZeroOfAConflictIsRefused() {
        load("aa", history("900001;0;21-Dec-2026", "900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));

        assertThatThrownBy(() -> review.accept(idOf("0"))).isInstanceOf(HeldRowNotAllowedException.class);

        assertThat(navs()).isEmpty();
        assertThat(decisions()).containsExactly("0 null", "5 null", "6 null");
    }

    @Test
    void aLineTooLongToHaveBeenKeptWholeIsRefused() {
        String name = "n".repeat(600);
        load("aa", HISTORY_HEADER + "\n900001;" + name + ";;;;;5;21-Dec-2026\n900001;" + name
                + ";;;;;6;21-Dec-2026\n");
        HeldRow row = review.rows(50).getFirst();

        assertThat(row.acceptable()).isFalse();
        assertThatThrownBy(() -> review.accept(row.id())).isInstanceOf(HeldRowNotAllowedException.class);
        assertThat(navs()).isEmpty();
    }

    @Test
    void aPriceRecordsTheVersionOfTheReaderThatProducedIt() {
        load("first", history("900001;10;21-Dec-2026"));
        assertThat(jdbc.queryForObject("select reader_version from marketdata.nav", Integer.class)).isEqualTo(1);
        load("second", history("900001;11;21-Dec-2026"));
        jdbc.update("update marketdata.nav set reader_version = 7");

        review.accept(jdbc.queryForObject("select id from marketdata.nav_held", Long.class));

        // Accepting reads the row again, with the reader of today.
        assertThat(jdbc.queryForObject("select reader_version from marketdata.nav", Integer.class)).isEqualTo(1);
    }

    @Test
    void aDecidedRowCannotBeDecidedAgain() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", history("900001;11;21-Dec-2026"));
        long id = idOf("11");
        review.accept(id);

        assertThatThrownBy(() -> review.accept(id)).isInstanceOf(HeldRowNotAllowedException.class);
        assertThatThrownBy(() -> review.reject(id)).isInstanceOf(HeldRowNotAllowedException.class);

        load("cc", history("900001;12;21-Dec-2026"));
        review.reject(idOf("12"));
        assertThatThrownBy(() -> review.reject(idOf("12"))).isInstanceOf(HeldRowNotAllowedException.class);
        assertThat(changes()).hasSize(1);
        assertThat(published()).hasSize(1);
    }

    @Test
    void anUnknownRowIsNotFound() {
        assertThatThrownBy(() -> review.accept(999_999)).isInstanceOf(HeldRowNotFoundException.class);
        assertThatThrownBy(() -> review.reject(999_999)).isInstanceOf(HeldRowNotFoundException.class);
    }

    @Test
    void acceptingThePriceThatIsAlreadyStoredChangesAndPublishesNothing() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", history("900001;11;21-Dec-2026"));
        load("cc", history("900001;11.0;21-Dec-2026"));
        review.accept(idOf("11"));

        review.accept(idOf("11.0"));

        assertThat(navs()).containsExactly("900001 2026-12-21 11 bb 2");
        assertThat(changes()).hasSize(1);
        assertThat(published()).hasSize(1);
        assertThat(decisions()).containsExactlyInAnyOrder("11 ACCEPTED", "11.0 ACCEPTED");
    }

    @Test
    void aFailureLeavesNothing() {
        load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));
        var failing = new JdbcHeldReview(jdbc, transactions, event -> {
            events.publish(event);
            throw new IllegalStateException("made-up failure");
        }, CLOCK);

        assertThatThrownBy(() -> failing.accept(idOf("5"))).hasMessage("made-up failure");

        assertThat(navs()).isEmpty();
        assertThat(history.scheme(900001)).isEmpty();
        assertThat(changes()).isEmpty();
        assertThat(published()).isEmpty();
        assertThat(decisions()).containsExactly("5 null", "6 null");
    }

    @Test
    void reloadingTheOldAndTheNewFileAfterACorrectionHoldsNothingNew() {
        String old = history("900001;10;21-Dec-2026");
        String changed = history("900001;11;21-Dec-2026");
        load("aa", old);
        load("bb", changed);
        review.accept(idOf("11"));
        List<String> held = held();

        assertThat(load("aa", old).counts()).isEqualTo(new LoadCounts(0, 0, 0));
        assertThat(load("bb", changed).counts()).isEqualTo(new LoadCounts(0, 0, 0));
        // The replaced value is known by the number, not by the line.
        assertThat(load("cc", history("900001;10.00;21-Dec-2026")).counts()).isEqualTo(new LoadCounts(0, 0, 0));

        assertThat(held()).isEqualTo(held);
        assertThat(navs()).containsExactly("900001 2026-12-21 11 bb 2");
    }

    @Test
    void reloadingTheFilesOfADecidedConflictHoldsNothingNew() {
        String conflicting = history("900001;0;21-Dec-2026", "900001;5;21-Dec-2026", "900001;6;21-Dec-2026");
        String single = history("900001;7;21-Dec-2026");
        load("aa", conflicting);
        load("bb", single);
        review.accept(idOf("6"));
        List<String> held = held();

        assertThat(load("aa", conflicting).counts()).isEqualTo(new LoadCounts(0, 0, 0));
        load("bb", single);
        // Another line with a value that was turned down.
        load("cc", NavLayout.LATEST, LATEST_HEADER + "\n900001;-;-;Other name;;;5.00;21-Dec-2026\n");

        assertThat(held()).isEqualTo(held);
        assertThat(navs()).containsExactly("900001 2026-12-21 6 aa 4");
    }

    @Test
    void aValueNeverDecidedOnIsStillHeld() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", history("900001;11;21-Dec-2026"));
        review.accept(idOf("11"));

        assertThat(load("cc", history("900001;12;21-Dec-2026")).counts()).isEqualTo(new LoadCounts(0, 1, 0));
    }

    @Test
    void anEarlierPriceCanBePutBack() {
        load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));
        review.accept(idOf("6"));

        review.accept(idOf("5"));

        assertThat(navs()).containsExactly("900001 2026-12-21 5 aa 2");
        assertThat(changes()).extracting(change -> change.substring(0, change.lastIndexOf(' ')))
                .containsExactly("900001 2026-12-21 6", "900001 2026-12-21 6 5");
        assertThat(load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026")).counts())
                .isEqualTo(new LoadCounts(0, 0, 0));
    }

    @Test
    void aLoadPreparedBeforeACorrectionMustBePreparedAgain() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", history("900001;11;21-Dec-2026"));
        NavLoad stale = prepare("cc", NavLayout.HISTORY, history("900001;10;21-Dec-2026"));
        NavLoad staleHeld = prepare("dd", NavLayout.HISTORY, history("900001;10.0;21-Dec-2026"));
        review.accept(idOf("11"));
        List<String> held = held();

        assertThatThrownBy(() -> apply(stale)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> apply(staleHeld)).isInstanceOf(IllegalStateException.class);
        assertThat(held()).isEqualTo(held);
    }

    @Test
    void twoDecisionsOnOneKeyAtOnceStoreOnePrice() {
        load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026"));
        long five = idOf("5");
        long six = idOf("6");

        atOnce(() -> review.accept(five), () -> review.accept(six));

        // The second sees what the first did, so its change starts from the first's price.
        assertThat(navs()).hasSize(1);
        List<String> changes = jdbc.queryForList(
                "select concat_ws(' ', coalesce(old_nav::text, 'none'), new_nav) from marketdata.nav_change order by id",
                String.class);
        assertThat(changes).hasSize(2);
        String first = changes.getFirst().split(" ")[1];
        assertThat(changes.getFirst()).isEqualTo("none " + first);
        assertThat(changes.getLast()).startsWith(first + " ");
        assertThat(navs().getFirst().split(" ")[2]).isEqualTo(changes.getLast().split(" ")[1]);
    }

    @Test
    void anAcceptAndARejectOfOneRowAtOnceDoNotBothActOnAnOpenRow() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", history("900001;11;21-Dec-2026"));
        long id = idOf("11");

        atOnce(() -> review.accept(id), () -> review.reject(id));

        // Either order ends accepted: a reject after it is refused, and a rejected row can be accepted.
        assertThat(decisions()).containsExactly("11 ACCEPTED");
        assertThat(changes()).hasSize(1);
    }

    @Test
    void openRowsAreListedFirst() {
        load("aa", history("900001;10;21-Dec-2026"));
        load("bb", history("900001;11;21-Dec-2026"));
        load("cc", history("900001;12;21-Dec-2026"));
        review.reject(idOf("12"));

        assertThat(review.rows(50)).extracting(HeldRow::resolution).containsExactly(null, Resolution.REJECTED);
        assertThat(review.rows(1)).singleElement()
                .satisfies(row -> {
                    assertThat(row.id()).isEqualTo(idOf("11"));
                    assertThat(row.acceptable()).isTrue();
                    assertThat(row.fileSha256()).isEqualTo("bb");
                    assertThat(row.lineNumber()).isEqualTo(2);
                    assertThat(row.heldAt()).isEqualTo(CLOCK.instant());
                });
    }

    @Test
    void anAcceptedConflictNoLongerBlocksAllotmentAndARejectedOneStillDoes() {
        jdbc.update("insert into marketdata.nav_coverage (id, covered_through, full_from) "
                + "values (1, '2026-12-23', '2026-12-01')");
        load("aa", history("900001;5;21-Dec-2026", "900001;6;21-Dec-2026", "900001;7;22-Dec-2026"));
        review.reject(idOf("5"));
        review.reject(idOf("6"));
        assertThat(history.allotmentNav(900001, DAY, 10)).isEmpty();

        review.accept(idOf("6"));

        assertThat(history.allotmentNav(900001, DAY, 10)).hasValueSatisfying(point -> {
            assertThat(point.date()).isEqualTo(DAY);
            assertThat(point.nav()).isEqualByComparingTo("6");
        });
    }

    @Test
    void aJumpIsHeldUntilTheOwnerAcceptsIt() {
        load("aa", history("900001;100;18-Dec-2026"));

        NavLoad load = load("bb", history("900001;10000;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(navs()).containsExactly("900001 2026-12-18 100 aa 2");
        assertThat(review.rows(50)).singleElement()
                .satisfies(row -> assertThat(row.reason()).isEqualTo(HoldReason.PRICE_JUMP.text()))
                .satisfies(row -> assertThat(row.acceptable()).isTrue());

        review.accept(idOf("10000"));

        assertThat(navs()).containsExactly("900001 2026-12-18 100 aa 2", "900001 2026-12-21 10000 bb 2");
        assertThat(decisions()).containsExactly("10000 ACCEPTED");
        assertThat(published()).singleElement().asString().contains("\"oldNav\":null", "\"newNav\":\"10000\"");
    }

    @Test
    void aRejectedJumpIsNeverStoredOrAskedAboutAgain() {
        String first = history("900001;100;18-Dec-2026");
        String jump = history("900001;10000;21-Dec-2026");
        load("aa", first);
        load("bb", jump);
        review.reject(idOf("10000"));
        List<String> held = held();

        assertThat(load("bb", jump).counts()).isEqualTo(new LoadCounts(0, 0, 0));
        assertThat(load("cc", history("900001;10000.00;21-Dec-2026")).counts()).isEqualTo(new LoadCounts(0, 0, 0));
        assertThat(navs()).containsExactly("900001 2026-12-18 100 aa 2");

        assertThat(load("dd", history("900001;101;21-Dec-2026")).counts()).isEqualTo(new LoadCounts(1, 0, 0));
        assertThat(load("bb", jump).counts()).isEqualTo(new LoadCounts(0, 0, 0));
        assertThat(held()).isEqualTo(held);
    }

    @Test
    void aNewLevelNeedsOneAcceptanceAndAReload() {
        String file = history("900001;100;16-Dec-2026", "900001;10000;17-Dec-2026",
                "900001;10001;18-Dec-2026", "900001;10002;21-Dec-2026");
        assertThat(load("aa", file).counts()).isEqualTo(new LoadCounts(1, 3, 0));

        review.accept(idOf("10000"));
        assertThat(load("aa", file).counts()).isEqualTo(new LoadCounts(2, 0, 0));

        assertThat(navs()).hasSize(4);
        assertThat(decisions()).containsExactly("10000 ACCEPTED", "10001 ACCEPTED", "10002 ACCEPTED");
        assertThat(load("bb", history("900001;10003;22-Dec-2026")).counts()).isEqualTo(new LoadCounts(1, 0, 0));
    }

    @Test
    void aLevelHeldForWeeksDoesNotPassWhenTheAcceptedPriceGrowsOld() {
        load("aa", history("900001;100;02-Nov-2026"));
        load("bb", history("900001;10000;16-Nov-2026"));
        load("cc", history("900001;10001;01-Dec-2026"));

        assertThat(load("dd", history("900001;10002;21-Dec-2026")).counts()).isEqualTo(new LoadCounts(0, 1, 0));

        assertThat(navs()).containsExactly("900001 2026-11-02 100 aa 2");
    }

    @Test
    void aNewSchemeAndAPriceAfterALongGapAreStored() {
        load("aa", history("900001;100;02-Nov-2026"));

        NavLoad load = load("bb", history("900001;10000;21-Dec-2026", "900002;10000;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(2, 0, 0));
    }

    @Test
    void anOlderRangeLoadedLaterIsCheckedAgainstTheNewerPrices() {
        load("aa", history("900001;100;01-Dec-2026"));

        NavLoad load = load("bb", history("900001;10000;28-Oct-2026", "900001;100;30-Oct-2026",
                "900001;101;31-Oct-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(2, 1, 0));
    }

    @Test
    void aWholeWrongOlderRangeIsHeldAndSoIsTheOneBeforeIt() {
        load("aa", history("900001;100;01-Dec-2026"));

        assertThat(load("bb", history("900001;10000;02-Nov-2026", "900001;10001;30-Nov-2026")).counts())
                .isEqualTo(new LoadCounts(0, 2, 0));
        assertThat(load("cc", NavLayout.LATEST, LATEST_HEADER + "\n900001;-;-;Fund;;;10002;30-Oct-2026\n").counts())
                .isEqualTo(new LoadCounts(0, 1, 0));
        assertThat(navs()).containsExactly("900001 2026-12-01 100 aa 2");
    }

    @Test
    void aLoadPreparedBeforeAPriceNearItWasStoredMustBePreparedAgain() {
        NavLoad stale = prepare("aa", NavLayout.HISTORY, history("900001;10000;21-Dec-2026"));
        load("bb", history("900001;100;18-Dec-2026"));

        assertThatThrownBy(() -> apply(stale)).isInstanceOf(IllegalStateException.class);

        assertThat(load("aa", history("900001;10000;21-Dec-2026")).counts()).isEqualTo(new LoadCounts(0, 1, 0));
    }

    @Test
    void aHeldJumpKeepsPurchasesOfItsDateWaiting() {
        jdbc.update("insert into marketdata.nav_coverage (id, covered_through, full_from) "
                + "values (1, '2026-12-23', '2026-12-01')");
        load("aa", history("900001;100;18-Dec-2026", "900001;10000;21-Dec-2026", "900001;101;22-Dec-2026"));

        assertThat(history.allotmentNav(900001, DAY, 10)).isEmpty();

        review.accept(idOf("10000"));

        assertThat(history.allotmentNav(900001, DAY, 10))
                .hasValueSatisfying(point -> assertThat(point.date()).isEqualTo(DAY));
    }

    @Test
    void aJumpOfAFundThatAFollowedOnlyLoadWouldNotStoreIsNotHeld() {
        jdbc.update("insert into marketdata.followed_scheme (scheme_code) values (900001)");
        NavLoad load = prepareFollowedOnly("aa", history("900001;100;18-Dec-2026", "900001;101;21-Dec-2026",
                "900002;100;18-Dec-2026", "900002;10000;21-Dec-2026"));

        assertThat(load.counts()).isEqualTo(new LoadCounts(2, 0, 0));
    }

    /** Starts both while the held table is locked, so that neither has read anything when released. */
    private void atOnce(Runnable one, Runnable other) {
        List<CompletableFuture<Void>> started = new java.util.ArrayList<>();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            new NavTables(jdbc).lockHeld();
            started.add(CompletableFuture.runAsync(one));
            started.add(CompletableFuture.runAsync(other));
            awaitWaiting(2);
        });
        for (CompletableFuture<Void> decision : started) {
            decision.orTimeout(10, TimeUnit.SECONDS)
                    .exceptionally(e -> {
                        if (!(e.getCause() instanceof HeldRowNotAllowedException)) {
                            throw new AssertionError(e);
                        }
                        return null;
                    })
                    .join();
        }
    }

    private void awaitWaiting(int count) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (jdbc.queryForObject("""
                select count(*) from pg_locks
                where not granted and relation = 'marketdata.nav_held'::regclass
                """, Integer.class) < count) {
            assertThat(System.nanoTime()).isLessThan(deadline);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(10));
        }
    }

    private long idOf(String nav) {
        return jdbc.queryForObject(
                "select id from marketdata.nav_held where split_part(raw_line, ';', 7) = ?", Long.class, nav);
    }

    private List<String> navs() {
        return jdbc.queryForList("""
                select concat_ws(' ', scheme_code, nav_date, nav, file_sha256, line_number)
                from marketdata.nav order by scheme_code, nav_date
                """, String.class);
    }

    private List<String> changes() {
        return jdbc.queryForList("""
                select concat_ws(' ', scheme_code, nav_date, old_nav, new_nav, held_id)
                from marketdata.nav_change order by id
                """, String.class);
    }

    private List<String> decisions() {
        return jdbc.queryForList("""
                select split_part(raw_line, ';', 7) || ' ' || coalesce(resolution, 'null')
                from marketdata.nav_held order by 1
                """, String.class);
    }

    private List<String> held() {
        return jdbc.queryForList("""
                select concat_ws(' ', raw_line, reason, resolution) from marketdata.nav_held order by id
                """, String.class);
    }

    private List<String> published() {
        return jdbc.queryForList("""
                select concat_ws(' ', event_type, event_version, payload) from engine.outbox
                where event_type = 'marketdata.nav-corrected' order by occurred_at
                """, String.class);
    }

    private NavLoad load(String sha256, String text) {
        return load(sha256, NavLayout.HISTORY, text);
    }

    private NavLoad load(String sha256, NavLayout layout, String text) {
        NavLoad load = prepare(sha256, layout, text);
        apply(load);
        return load;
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

    private NavLoad prepareFollowedOnly(String sha256, String text) {
        NavFile file = new NavFile(sha256, "http://localhost/" + sha256, "data/nav/" + sha256 + ".gz", 123,
                CLOCK.instant());
        try {
            return loader.prepareFollowedOnly(file, NavParser.parse(NavLayout.HISTORY, new StringReader(text)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void apply(NavLoad load) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> load.writes().run());
    }

    /** Short rows: scheme code, NAV, date. */
    private static String history(String... rows) {
        StringBuilder text = new StringBuilder(HISTORY_HEADER).append('\n');
        for (String row : rows) {
            String[] fields = row.split(";");
            text.append(String.join(";", fields[0], "Fund " + fields[0], "", "", "", "", fields[1], fields[2]))
                    .append('\n');
        }
        return text.toString();
    }
}
