package com.financeengine.research.internal.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/** 800 made-up equity funds with five years of weekday prices. */
@DatabaseTest
class RankingLoadIT {

    private static final int FUNDS = 800;
    // A date no other test uses, as a result is kept for the loaded range.
    private static final LocalDate AS_OF = LocalDate.of(2026, 3, 31);

    @Autowired
    private FundRankings rankings;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aGroupOfEightHundredFundsAnswersInUnderFifteenSeconds() {
        seed();

        long started = System.nanoTime();
        Ranking ranking = rankings.top(FundGroup.EQUITY, Optional.empty(), 20);
        Duration took = Duration.ofNanos(System.nanoTime() - started);

        LoggerFactory.getLogger(getClass()).info("Ranked {} funds in {} ms", FUNDS, took.toMillis());
        assertThat(ranking.state()).isEqualTo(RankingState.READY);
        assertThat(ranking.funds()).hasSize(20);
        assertThat(ranking.excluded()).isEmpty();
        assertThat(took).isLessThan(Duration.ofSeconds(15));
    }

    private void seed() {
        jdbc.sql("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at) "
                + "values ('load', 'HISTORY', 'url', 'load.gz', 1, now())").update();
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                        + "values (1, ?, ?, ?)")
                .params(AS_OF, AS_OF.minusYears(6), AS_OF.minusYears(6))
                .update();
        jdbc.sql("""
                insert into marketdata.nav_scheme
                    (scheme_code, name, plan, option_name, latest_nav_date, category)
                select code, 'Fund ' || code, 'Direct Plan', 'Growth', cast(:asOf as date),
                    'Open Ended Schemes(Equity Scheme - ' || (array['Large Cap', 'Mid Cap', 'Small Cap',
                        'Multi Cap', 'Flexi Cap', 'Focused', 'Value', 'Contra'])[1 + code % 8] || ' Fund)'
                from generate_series(1, :funds) as code
                """)
                .param("asOf", AS_OF)
                .param("funds", FUNDS)
                .update();
        // In parts, so that no statement reaches the statement timeout.
        for (int first = 1; first <= FUNDS; first += 100) {
            jdbc.sql("""
                    insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                    select code, day::date,
                        round((100 + (day::date - date '2021-01-01') * (code % 37 + 1) / 1000.0
                            + (day::date - date '2021-01-01') % 29)::numeric, 4),
                        'load', 1
                    from generate_series(:first, :first + 99) as code
                    cross join generate_series(cast(:from as date), cast(:to as date), interval '1 day') as day
                    where extract(isodow from day) < 6
                    """)
                    .param("first", first)
                    .param("from", AS_OF.minusYears(5).minusDays(14))
                    .param("to", AS_OF)
                    .update();
        }
        jdbc.sql("analyze marketdata.nav").update();
    }
}
