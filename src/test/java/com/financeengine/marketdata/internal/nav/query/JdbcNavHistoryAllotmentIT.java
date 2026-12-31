package com.financeengine.marketdata.internal.nav.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.store.NavChecks;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import com.financeengine.marketdata.internal.nav.store.NavLoad;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** Which price a purchase gets, and when none may be given yet. Made-up prices. */
@DatabaseTest
class JdbcNavHistoryAllotmentIT {

    private static final int FUND = 101;
    private static final int OTHER = 102;

    @Autowired
    private NavHistory history;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcTemplate template;

    @BeforeEach
    void seed() {
        jdbc.sql("insert into marketdata.nav_file values "
                + "('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
        scheme(FUND);
        scheme(OTHER);
    }

    @Test
    void aTradeDateWithAPriceTakesIt() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-10", "10.5000");
        price(FUND, "2026-12-11", "11");

        assertThat(allot("2026-12-10")).contains(point("2026-12-10", "10.5000"));
    }

    @Test
    void aHolidayTakesTheNextPrice() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-11", "10");
        price(FUND, "2026-12-14", "11");
        price(FUND, "2026-12-15", "12");

        assertThat(allot("2026-12-12")).contains(point("2026-12-14", "11"));
    }

    @Test
    void thereIsNoneBeforeTheFundHasALaterPrice() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-09", "10");
        price(OTHER, "2026-12-10", "10");

        assertThat(allot("2026-12-10")).isEmpty();
    }

    @Test
    void thereIsNoneForATradeDateBeforeFullFrom() {
        coverage("2026-12-10", "2026-12-31");
        price(FUND, "2026-12-09", "10");
        price(FUND, "2026-12-11", "11");

        assertThat(allot("2026-12-09")).isEmpty();
        assertThat(allot("2026-12-10")).contains(point("2026-12-11", "11"));
    }

    @Test
    void historyIsCompleteOnlyFromWhereItHasBeenLoaded() {
        assertThat(history.historyComplete(FUND, LocalDate.parse("2026-12-10"))).isFalse();

        coverage("2026-12-10", "2026-12-31");
        assertThat(history.historyComplete(FUND, LocalDate.parse("2026-12-09"))).isFalse();
        assertThat(history.historyComplete(FUND, LocalDate.parse("2026-12-10"))).isTrue();

        history.follow(FUND);
        jdbc.sql("update marketdata.followed_scheme set history_from = '2026-12-01'").update();
        assertThat(history.historyComplete(FUND, LocalDate.parse("2026-12-09"))).isTrue();
        assertThat(history.historyComplete(OTHER, LocalDate.parse("2026-12-09"))).isFalse();
    }

    @Test
    void thereIsNoneWhileNothingHasBeenCovered() {
        price(FUND, "2026-12-10", "10");

        assertThat(allot("2026-12-10")).isEmpty();
    }

    @Test
    void aPriceAfterCoveredThroughIsNotCertainToBeTheFirst() {
        coverage("2026-12-01", "2026-12-14");
        price(FUND, "2026-12-15", "10");

        assertThat(allot("2026-12-11")).isEmpty();

        jdbc.sql("update marketdata.nav_coverage set covered_through = '2026-12-15'").update();
        assertThat(allot("2026-12-11")).contains(point("2026-12-15", "10"));
    }

    @Test
    void theGapMayReachTheLimitButNotPassIt() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-20", "10");

        assertThat(allot("2026-12-10")).contains(point("2026-12-20", "10"));
        assertThat(allot("2026-12-09")).isEmpty();
        assertThat(history.allotmentNav(FUND, date("2026-12-09"), 11)).contains(point("2026-12-20", "10"));
        assertThat(history.allotmentNav(FUND, date("2026-12-19"), 0)).isEmpty();
    }

    @Test
    void aConflictOnTheTradeDateOrBeforeThePriceBlocksIt() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-15", "10");
        conflict(FUND, "2026-12-12");

        assertThat(allot("2026-12-11")).isEmpty();
        assertThat(allot("2026-12-12")).isEmpty();
        assertThat(allot("2026-12-13")).contains(point("2026-12-15", "10"));
    }

    @Test
    void conflictsOutsideThatSpanOrOfAnotherFundDoNotBlock() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-15", "10");
        conflict(FUND, "2026-12-09");
        conflict(FUND, "2026-12-16");
        conflict(OTHER, "2026-12-12");

        assertThat(allot("2026-12-10")).contains(point("2026-12-15", "10"));
    }

    @Test
    void aFollowedFundWithItsOwnHistoryFromIsCompleteFromThere() {
        coverage("2026-12-10", "2026-12-31");
        price(FUND, "2026-11-02", "10");
        price(OTHER, "2026-11-02", "20");
        history.follow(FUND);
        history.follow(OTHER);
        jdbc.sql("update marketdata.followed_scheme set history_from = '2026-11-01' where scheme_code = 101")
                .update();

        assertThat(allot("2026-11-01")).contains(point("2026-11-02", "10"));
        assertThat(allot("2026-10-31")).isEmpty();
        assertThat(history.allotmentNav(OTHER, date("2026-11-01"), 10)).isEmpty();
    }

    @Test
    void aFollowedFundWithoutOneIsCompleteFromFullFrom() {
        coverage("2026-12-10", "2026-12-31");
        price(FUND, "2026-12-11", "10");
        history.follow(FUND);

        assertThat(allot("2026-12-09")).isEmpty();
        assertThat(allot("2026-12-10")).contains(point("2026-12-11", "10"));
    }

    @Test
    void followingAgainKeepsWhatIsKnownOfTheHistory() {
        history.follow(FUND);
        jdbc.sql("update marketdata.followed_scheme set history_from = '2026-11-01'").update();

        history.follow(FUND);

        assertThat(followed()).containsExactly("101 2026-11-01");
    }

    @Test
    void followingJoinsTheCallersTransaction() {
        transaction.executeWithoutResult(status -> {
            history.follow(FUND);
            status.setRollbackOnly();
        });
        assertThat(followed()).isEmpty();

        transaction.executeWithoutResult(status -> history.follow(FUND));
        assertThat(followed()).containsExactly("101 none");
    }

    @Test
    void aBadNavInTheCoveredRangeDoesNotGiveTheNextDaysPrice() throws IOException {
        coverage("2026-12-01", "2026-12-31");
        load("900001;Fund;;;;;N.A.;10-Dec-2026", "900001;Fund;;;;;11;11-Dec-2026");

        assertThat(history.allotmentNav(900001, date("2026-12-10"), 10)).isEmpty();
        assertThat(history.allotmentNav(900001, date("2026-12-09"), 10)).isEmpty();
        assertThat(history.allotmentNav(900001, date("2026-12-11"), 10)).contains(point("2026-12-11", "11"));
    }

    @Test
    void aZeroAfterARealPriceDoesNotGiveTheNextDaysPrice() throws IOException {
        coverage("2026-12-01", "2026-12-31");
        load("900001;Fund;;;;;10;09-Dec-2026", "900001;Fund;;;;;0;10-Dec-2026",
                "900001;Fund;;;;;11;11-Dec-2026");

        assertThat(history.allotmentNav(900001, date("2026-12-10"), 10)).isEmpty();
    }

    @Test
    void aHeldRowDoesNotBlockADateThatHasAStoredPrice() throws IOException {
        coverage("2026-12-01", "2026-12-31");
        load("900001;Fund;;;;;N.A.;10-Dec-2026", "900001;Fund;;;;;10;10-Dec-2026",
                "900001;Fund;;;;;N.A.;11-Dec-2026");

        assertThat(history.allotmentNav(900001, date("2026-12-10"), 10)).contains(point("2026-12-10", "10"));
    }

    @Test
    void aHeldRowOfAnotherFundOrOfNoFundDoesNotBlock() throws IOException {
        coverage("2026-12-01", "2026-12-31");
        load("900002;Fund;;;;;N.A.;10-Dec-2026", "junk;Fund;;;;;1;10-Dec-2026",
                "900001;Fund;;;;;11;11-Dec-2026");

        assertThat(history.allotmentNav(900001, date("2026-12-10"), 10)).contains(point("2026-12-11", "11"));
    }

    @Test
    void aHistoryFromLaterThanFullFromHoldsBackEarlierTradeDates() {
        coverage("2026-12-01", "2026-12-31");
        price(FUND, "2026-12-11", "10");
        history.follow(FUND);
        jdbc.sql("update marketdata.followed_scheme set history_from = '2026-12-10'").update();

        assertThat(allot("2026-12-09")).isEmpty();
        assertThat(allot("2026-12-10")).contains(point("2026-12-11", "10"));
    }

    @Test
    void anUnknownSchemeMayBeFollowed() {
        history.follow(999);

        assertThat(followed()).containsExactly("999 none");
    }

    // Through the real parser and loader, so that the held rows are those a load would write.
    private void load(String... rows) throws IOException {
        String text = "Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;"
                + "ISIN Div Reinvestment;Net Asset Value;Date\n" + String.join("\n", rows) + "\n";
        var clock = Clock.fixed(Instant.parse("2026-12-31T10:00:00Z"), ZoneOffset.UTC);
        var loader = new NavLoader(template, clock, ZoneOffset.UTC, new NavChecks(1, new BigDecimal("100")));
        NavLoad load = loader.prepare(new NavFile("def", "url", "path", 1, clock.instant()),
                NavParser.parse(NavLayout.HISTORY, new StringReader(text)));
        transaction.executeWithoutResult(status -> load.writes().run());
    }

    private Optional<NavPoint> allot(String tradeDate) {
        return history.allotmentNav(FUND, date(tradeDate), 10);
    }

    private List<String> followed() {
        return jdbc.sql("select scheme_code || ' ' || coalesce(history_from::text, 'none') "
                + "from marketdata.followed_scheme").query(String.class).list();
    }

    private void scheme(int code) {
        jdbc.sql("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                + "values (?, 'Made-up Fund', '2026-12-22')").param(code).update();
    }

    private void coverage(String fullFrom, String coveredThrough) {
        jdbc.sql("insert into marketdata.nav_coverage (id, full_from, covered_through) "
                + "values (1, ?::date, ?::date)").params(fullFrom, coveredThrough).update();
    }

    private void price(int code, String date, String nav) {
        jdbc.sql("insert into marketdata.nav values (?, ?::date, ?::numeric, 'abc', 2)")
                .params(code, date, nav).update();
    }

    private void conflict(int code, String date) {
        jdbc.sql("insert into marketdata.nav_held "
                        + "(file_sha256, line_number, raw_line, reason, held_at, scheme_code, nav_date) "
                        + "values ('abc', 3, ?, 'conflicting prices for this scheme and date', now(), ?, ?::date)")
                .params(code + " " + date, code, date).update();
    }

    private static LocalDate date(String text) {
        return LocalDate.parse(text);
    }

    private static NavPoint point(String date, String nav) {
        return new NavPoint(date(date), new BigDecimal(nav));
    }
}
