package com.financeengine.marketdata.internal.nav.workflow;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The last date for which a history range has been loaded (ADR 0011). */
class NavCoverage {

    private final JdbcClient jdbc;

    NavCoverage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<LocalDate> coveredThrough() {
        return jdbc.sql("select covered_through from marketdata.nav_coverage where id = 1")
                .query(LocalDate.class)
                .optional();
    }

    /** Moves coverage forward to the date; never back. */
    void advance(LocalDate through) {
        jdbc.sql("""
                insert into marketdata.nav_coverage (id, covered_through) values (1, ?)
                on conflict (id) do update
                set covered_through = greatest(nav_coverage.covered_through, excluded.covered_through)
                """)
                .param(through)
                .update();
    }
}
