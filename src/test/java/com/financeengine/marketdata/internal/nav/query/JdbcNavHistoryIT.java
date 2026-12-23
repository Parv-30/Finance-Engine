package com.financeengine.marketdata.internal.nav.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class JdbcNavHistoryIT {

    @Autowired
    private NavHistory history;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        jdbc.sql("insert into marketdata.nav_file values "
                + "('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
        scheme(101, "Made-up Growth Fund", "INF000000AA1", "INF000000AB9");
        scheme(102, "Another 101 Fund", null, null);
        scheme(103, "Fifty% Equity_Fund \\ One", null, null);
        jdbc.sql("insert into marketdata.nav values "
                + "(101, '2026-12-22', 11.5000, 'abc', 3), "
                + "(101, '2026-12-18', 10.123456789012345, 'abc', 2), "
                + "(101, '2026-12-21', 11, 'abc', 4), "
                + "(102, '2026-12-23', 99, 'abc', 5)").update();
    }

    @ParameterizedTest
    @ValueSource(strings = {"growth fu", "MADE-UP", "INF000000AA1", "inf000000ab9"})
    void findsByPartOfTheNameOrByAWholeIsinInAnyCase(String text) {
        assertThat(history.search(text, 50)).extracting(Scheme::schemeCode).containsExactly(101);
    }

    @Test
    void anExactCodeComesBeforeNamesThatHoldTheSameDigits() {
        assertThat(history.search("101", 50)).extracting(Scheme::schemeCode).containsExactly(101, 102);
        assertThat(history.search("101", 1)).extracting(Scheme::schemeCode).containsExactly(101);
    }

    @Test
    void partOfACodeOrIsinFindsNothing() {
        assertThat(history.search("10", 50)).extracting(Scheme::schemeCode).containsExactly(102);
        assertThat(history.search("INF000000", 50)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"%", "_", "\\", "y% E", "y_F"})
    void wildcardCharactersAreOrdinaryText(String text) {
        assertThat(history.search(text, 50)).extracting(Scheme::schemeCode).containsExactly(103);
    }

    @Test
    void resultsAreInNameOrderUpToTheLimit() {
        assertThat(history.search("fund", 50)).extracting(Scheme::schemeCode).containsExactly(102, 103, 101);
        assertThat(history.search("fund", 2)).extracting(Scheme::schemeCode).containsExactly(102, 103);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 51})
    void aLimitOutsideOneToFiftyIsRefused(int limit) {
        assertThatIllegalArgumentException().isThrownBy(() -> history.search("fund", limit));
    }

    @Test
    void oneSchemeByItsCode() {
        assertThat(history.scheme(101))
                .contains(new Scheme(101, "Made-up Growth Fund", "Direct", "Growth", "INF000000AA1"));
        assertThat(history.scheme(999)).isEmpty();
    }

    @Test
    void theLatestPriceKeepsItsDigits() {
        assertThat(history.latest(101)).contains(point("2026-12-22", "11.5000"));
        assertThat(history.latest(103)).isEmpty();
    }

    @Test
    void theSeriesIsInDateOrderAndIncludesBothEnds() {
        assertThat(history.series(101, date("2026-12-18"), date("2026-12-21"))).containsExactly(
                point("2026-12-18", "10.123456789012345"), point("2026-12-21", "11"));
        assertThat(history.series(101, date("2026-12-22"), date("2026-12-22")))
                .containsExactly(point("2026-12-22", "11.5000"));
        assertThat(history.series(101, date("2026-12-22"), date("2026-12-18"))).isEmpty();
        assertThat(history.series(999, date("2026-12-01"), date("2026-12-31"))).isEmpty();
    }

    private void scheme(int code, String name, String isinGrowth, String isinReinvestment) {
        jdbc.sql("insert into marketdata.nav_scheme (scheme_code, isin_growth, isin_reinvestment, name, plan, "
                        + "option_name, latest_nav_date) values (?, ?, ?, ?, 'Direct', 'Growth', '2026-12-22')")
                .params(code, isinGrowth, isinReinvestment, name)
                .update();
    }

    private static LocalDate date(String text) {
        return LocalDate.parse(text);
    }

    private static NavPoint point(String date, String nav) {
        return new NavPoint(date(date), new BigDecimal(nav));
    }
}
