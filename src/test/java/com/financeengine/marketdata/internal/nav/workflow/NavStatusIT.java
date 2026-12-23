package com.financeengine.marketdata.internal.nav.workflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.HeldNav;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import com.financeengine.support.DatabaseTest;
import java.time.Instant;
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
        assertThat(status.held(50)).isEmpty();
    }

    @Test
    void summarisesWhatIsStoredAndListsHeldRowsNewestFirst() {
        jdbc.sql("insert into marketdata.nav_file values "
                + "('abc', 'LATEST', 'http://127.0.0.1/a', 'abc.gz', 1, now())").update();
        jdbc.sql("insert into marketdata.nav_scheme (scheme_code, name, latest_nav_date) "
                + "values (1, 'Made-up Fund', '2026-12-22')").update();
        jdbc.sql("insert into marketdata.nav values (1, '2026-12-21', 10, 'abc', 2), "
                + "(1, '2026-12-22', 11, 'abc', 3)").update();
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from) "
                + "values (1, '2026-12-23', '2026-12-16')").update();
        hold(4, "older row", "2026-12-22T01:00:00Z");
        hold(5, "newer row", "2026-12-23T01:00:00Z");

        assertThat(status.summary()).isEqualTo(new NavSummary(
                Optional.of(LocalDate.of(2026, 12, 23)), Optional.of(LocalDate.of(2026, 12, 22)), 1, 2, 2));
        assertThat(status.held(1)).containsExactly(new HeldNav("made-up reason", "abc", 5, "newer row",
                Instant.parse("2026-12-23T01:00:00Z")));
        assertThat(status.held(50)).extracting(HeldNav::rawLine).containsExactly("newer row", "older row");
    }

    private void hold(int line, String text, String at) {
        jdbc.sql("insert into marketdata.nav_held (file_sha256, line_number, raw_line, reason, held_at) "
                        + "values ('abc', ?, ?, 'made-up reason', ?::timestamptz)")
                .params(line, text, at)
                .update();
    }
}
