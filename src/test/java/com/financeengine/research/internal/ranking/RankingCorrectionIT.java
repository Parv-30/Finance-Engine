package com.financeengine.research.internal.ranking;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.support.DatabaseTest;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class RankingCorrectionIT {

    // A date no other test uses, as a result is kept for the loaded range.
    private static final LocalDate AS_OF = LocalDate.of(2026, 2, 27);

    @Autowired
    private FundRankings rankings;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aCorrectedPriceAndARenamedFundShowAtOnceThoughTheLoadedRangeIsTheSame() {
        seed();
        assertThat(best().schemeCode()).isEqualTo(5);

        // fund 1 ends a tenth higher, which makes its return the best
        jdbc.sql("update marketdata.nav set nav = nav * 1.10 where scheme_code = 1 and nav_date > ?")
                .param(AS_OF.minusMonths(1))
                .update();
        assertThat(best().schemeCode()).isEqualTo(1);

        jdbc.sql("update marketdata.nav_scheme set name = 'Renamed' where scheme_code = 1").update();
        assertThat(best().name()).isEqualTo("Renamed");
    }

    private RankedFund best() {
        Ranking ranking = rankings.top(FundGroup.EQUITY, Optional.empty(), 1);
        return ranking.funds().getFirst();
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
                    'Open Ended Schemes(Equity Scheme - Large Cap Fund)'
                from generate_series(1, 5) as code
                """)
                .param("asOf", AS_OF)
                .update();
        // steady growth, faster the higher the code
        jdbc.sql("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                select code, day::date,
                    round((100 + (day::date - date '2021-01-01') * code / 1000.0)::numeric, 4), 'load', 1
                from generate_series(1, 5) as code
                cross join generate_series(cast(:from as date), cast(:to as date), interval '1 day') as day
                where extract(isodow from day) < 6
                """)
                .param("from", AS_OF.minusYears(5).minusDays(14))
                .param("to", AS_OF)
                .update();
    }
}
