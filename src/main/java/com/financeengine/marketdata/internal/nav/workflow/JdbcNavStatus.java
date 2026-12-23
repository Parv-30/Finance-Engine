package com.financeengine.marketdata.internal.nav.workflow;

import com.financeengine.marketdata.api.HeldNav;
import com.financeengine.marketdata.api.NavStatus;
import com.financeengine.marketdata.api.NavSummary;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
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
                       (select count(*) from marketdata.nav_held)
                """)
                .query((row, number) -> new NavSummary(
                        Optional.ofNullable(row.getObject(1, LocalDate.class)),
                        Optional.ofNullable(row.getObject(2, LocalDate.class)),
                        row.getLong(3), row.getLong(4), row.getLong(5)))
                .single();
    }

    @Override
    public List<HeldNav> held(int limit) {
        return jdbc.sql("""
                select reason, file_sha256, line_number, raw_line, held_at from marketdata.nav_held
                order by held_at desc, id desc
                limit ?
                """)
                .param(limit)
                .query((row, number) -> new HeldNav(row.getString(1), row.getString(2), row.getInt(3),
                        row.getString(4), row.getObject(5, OffsetDateTime.class).toInstant()))
                .list();
    }
}
