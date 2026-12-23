package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import com.financeengine.support.DatabaseTest;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class NavStatusIT {

    @Autowired
    private NavStatus status;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void nothingCollectedYet() {
        assertThat(status.summary()).isEqualTo(new NavSummary(Optional.empty(), Optional.empty(), 0, 0, 0));
    }

    @Test
    void summarisesWhatIsStoredAndCountsOnlyOpenHeldRows() {
        jdbc.sql("insert into marketdata.nav_file values "
                + "('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
        jdbc.sql("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                + "values (1, 'Made-up Fund', '2026-12-22')").update();
        jdbc.sql("insert into marketdata.nav values (1, '2026-12-21', 10, 'abc', 2), "
                + "(1, '2026-12-22', 11, 'abc', 3)").update();
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from) "
                + "values (1, '2026-12-23', '2026-12-16')").update();
        hold(4, "open row");
        hold(5, "another open row");
        hold(6, "decided row");
        jdbc.sql("update marketdata.nav_held set resolution = 'REJECTED', resolved_at = now() "
                + "where raw_line = 'decided row'").update();

        assertThat(status.summary()).isEqualTo(new NavSummary(
                Optional.of(LocalDate.of(2026, 12, 23)), Optional.of(LocalDate.of(2026, 12, 22)), 1, 2, 2));
    }

    private void hold(int line, String text) {
        jdbc.sql("insert into marketdata.nav_held (file_sha256, line_number, raw_line, reason, held_at) "
                        + "values ('abc', ?, ?, 'made-up reason', now())")
                .params(line, text)
                .update();
    }
}
