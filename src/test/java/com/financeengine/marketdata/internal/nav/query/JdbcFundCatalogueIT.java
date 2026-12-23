package com.financeengine.marketdata.internal.nav.query;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.LeftOut;
import com.financeengine.marketdata.api.LeftOutReason;
import com.financeengine.marketdata.api.ListedFund;
import com.financeengine.marketdata.api.LoadedRange;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.support.DatabaseTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class JdbcFundCatalogueIT {

    private static final String LARGE = "Open Ended Schemes(Equity Scheme - Large Cap Fund)";
    private static final String ETF = "Open Ended Schemes(Exchange Traded Funds (ETFs) - Equity)";
    private static final String GOLD_ETF = "Open Ended Schemes(Other Scheme - Gold ETF)";
    private static final String CLOSED_ENDED = "Close Ended Schemes(Debt Scheme - Liquid Fund)";
    private static final LocalDate RECENT = LocalDate.of(2026, 6, 30);
    private static final LocalDate OLD = LocalDate.of(2024, 1, 5);

    @Autowired
    private FundCatalogue catalogue;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        jdbc.sql("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at) "
                + "values ('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
    }

    @Test
    void listsDirectGrowthFundsTheClosedOnesIncluded() {
        scheme(1, LARGE, "Direct Plan", "Growth", RECENT);
        scheme(2, LARGE, "Direct", "Cumulative", OLD);
        scheme(3, LARGE, "Regular Plan", "Growth", RECENT);
        scheme(4, LARGE, "Direct Plan", "IDCW", RECENT);
        scheme(5, ETF, "Direct Plan", "Growth", RECENT);
        scheme(6, null, "Direct Plan", "Growth", RECENT);

        assertThat(catalogue.directGrowthFunds()).containsExactly(
                new ListedFund(1, "Fund 1", LARGE), new ListedFund(2, "Fund 2", LARGE));
    }

    @Test
    void countsOpenEndedFundsLeftOutUnderOneReasonEach() {
        // an ETF with a blank plan is counted as an ETF only
        scheme(1, ETF, null, null, RECENT);
        scheme(2, GOLD_ETF, "Direct Plan", "Growth", RECENT);
        scheme(3, LARGE, null, "Growth", RECENT);
        scheme(4, LARGE, "Direct Plan", " ", RECENT);
        scheme(5, LARGE, "Direct Plan", "Unclaimed Growth", RECENT);
        scheme(6, LARGE, "Regular Plan", "Growth", RECENT);
        scheme(7, LARGE, "Direct Plan", "Growth", RECENT);
        scheme(8, LARGE, "Direct Plan", "IDCW", RECENT);
        scheme(9, CLOSED_ENDED, null, null, RECENT);
        scheme(10, null, null, null, RECENT);
        scheme(11, LARGE, null, null, RECENT.minusDays(8));
        scheme(12, LARGE, null, null, RECENT.minusDays(7));

        assertThat(catalogue.leftOut(RECENT.minusDays(7))).containsExactlyInAnyOrder(
                new LeftOut(ETF, LeftOutReason.ETF, 1),
                new LeftOut(GOLD_ETF, LeftOutReason.ETF, 1),
                new LeftOut(LARGE, LeftOutReason.NO_PLAN_OR_OPTION, 3),
                new LeftOut(LARGE, LeftOutReason.UNCLAIMED, 1));
    }

    @Test
    void thereIsNoLoadedRangeBeforeAnyHistory() {
        assertThat(catalogue.loadedRange()).isEmpty();
    }

    @Test
    void theRangeIsWhatEveryFundHasUntilADirectGrowthBackfillAndItsReloadFinish() {
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                        + "values (1, '2026-06-30', '2026-06-01', '2019-01-01')")
                .update();
        var recent = new LoadedRange(LocalDate.of(2026, 6, 1), RECENT);
        // held funds only: its files say nothing about the other funds
        job("BACKFILL", "HELD", "FINISHED", "2019-01-01", 1);
        job("RELOAD", "HELD", "FINISHED", null, 2);
        assertThat(catalogue.loadedRange()).contains(recent);

        job("BACKFILL", "DIRECT_GROWTH", "CANCELLED", "2020-01-01", 3);
        job("BACKFILL", "DIRECT_GROWTH", "FINISHED", "2021-06-16", 4);
        assertThat(catalogue.loadedRange()).contains(recent);

        job("RELOAD", "HELD", "RUNNING", null, 5);
        assertThat(catalogue.loadedRange()).contains(recent);

        jdbc.sql("update marketdata.nav_job set status = 'FINISHED' where status = 'RUNNING'").update();
        assertThat(catalogue.loadedRange()).contains(new LoadedRange(LocalDate.of(2021, 6, 16), RECENT));
    }

    @Test
    void seriesOfSeveralFundsWithinTheDatesInDateOrder() {
        scheme(1, LARGE, "Direct Plan", "Growth", RECENT);
        scheme(2, LARGE, "Direct Plan", "Growth", OLD);
        scheme(3, LARGE, "Direct Plan", "Growth", RECENT);
        nav(1, "2026-06-30", "12");
        nav(1, "2026-06-01", "11");
        nav(1, "2026-05-31", "10");
        nav(2, "2026-06-15", "20.5");
        nav(3, "2026-06-15", "30");

        var series = catalogue.series(List.of(1, 2, 99), LocalDate.of(2026, 6, 1), RECENT);

        assertThat(series).containsOnlyKeys(1, 2);
        assertThat(series.get(1)).containsExactly(
                new NavPoint(LocalDate.of(2026, 6, 1), new BigDecimal("11")),
                new NavPoint(RECENT, new BigDecimal("12")));
        assertThat(series.get(2)).hasSize(1);
        assertThat(catalogue.series(List.of(), OLD, RECENT)).isEmpty();
    }

    private void scheme(int code, String category, String plan, String option, LocalDate latest) {
        jdbc.sql("insert into marketdata.nav_scheme "
                        + "(scheme_code, name, plan, option_name, latest_nav_date, category) values (?, ?, ?, ?, ?, ?)")
                .params(code, "Fund " + code, plan, option, latest, category)
                .update();
    }

    private void nav(int code, String date, String nav) {
        jdbc.sql("insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number) "
                        + "values (?, cast(? as date), ?, 'abc', 1)")
                .params(code, date, new BigDecimal(nav))
                .update();
    }

    private void job(String kind, String scope, String status, String target, int minute) {
        jdbc.sql("insert into marketdata.nav_job (id, kind, scope, status, target_from, scheme_codes, sequence, "
                        + "created_at) values (?, ?, ?, ?, cast(? as date), '{}', 1, "
                        + "timestamptz '2026-07-01T00:00:00Z' + make_interval(mins => ?))")
                .params(UUID.randomUUID(), kind, scope, status, target, minute)
                .update();
    }
}
