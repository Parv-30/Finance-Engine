package com.financeengine.marketdata.internal.nav.workflow;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The dates for which history ranges have been loaded: every scheme is complete from
 * {@code full_from} to {@code covered_through} (ADR 0011, RFC 0003).
 */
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

    /**
     * Records a loaded range. Coverage moves forward to its end and never back. Where it starts is
     * taken from the first range only: each later one begins inside what is already covered.
     */
    void advance(LocalDate from, LocalDate through) {
        jdbc.sql("""
                insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) values (1, ?, ?, ?)
                on conflict (id) do update
                set covered_through = greatest(nav_coverage.covered_through, excluded.covered_through)
                """)
                .params(through, from, from)
                .update();
    }
}
