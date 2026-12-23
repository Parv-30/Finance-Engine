package com.financeengine.marketdata.internal.nav.workflow;

import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcNavStatus implements NavStatus {

    private final JdbcClient jdbc;

    JdbcNavStatus(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // One statement, so that the figures belong to the same moment.
    @Override
    public NavSummary summary() {
        return jdbc.sql("""
                select (select covered_through from marketdata.nav_coverage where id = 1),
                       (select max(nav_date) from marketdata.nav),
                       (select count(*) from marketdata.nav_scheme),
                       (select count(*) from marketdata.nav),
                       (select count(*) from marketdata.nav_held where resolution is null)
                """)
                .query((row, number) -> new NavSummary(
                        Optional.ofNullable(row.getObject(1, LocalDate.class)),
                        Optional.ofNullable(row.getObject(2, LocalDate.class)),
                        row.getLong(3), row.getLong(4), row.getLong(5)))
                .single();
    }
}
