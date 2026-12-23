package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;

/** The SQL of the NAV tables. */
final class NavTables {

    private static final int BATCH = 5_000;
    // A longer line would not fit in the index that keeps held rows unique.
    private static final int MAX_HELD_LINE = 500;

    private static final String ADD_SCHEME = """
            insert into marketdata.nav_scheme
                (scheme_code, isin_growth, isin_reinvestment, name, plan, option_name, latest_nav_date)
            values (?, ?, ?, ?, ?, ?, ?)
            on conflict (scheme_code) do
            """;

    private static final String REPLACE_IF_AS_NEW = """
            update set isin_growth = excluded.isin_growth, isin_reinvestment = excluded.isin_reinvestment,
                name = excluded.name, plan = excluded.plan, option_name = excluded.option_name,
                latest_nav_date = excluded.latest_nav_date
            where excluded.latest_nav_date >= nav_scheme.latest_nav_date
            """;

    private final JdbcTemplate jdbc;

    NavTables(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Map<NavKey, BigDecimal> storedNavs(Collection<NavKey> keys) {
        String[] codes = keys.stream().map(key -> Integer.toString(key.schemeCode())).toArray(String[]::new);
        String[] dates = keys.stream().map(key -> key.date().toString()).toArray(String[]::new);
        Map<NavKey, BigDecimal> navs = new HashMap<>();
        jdbc.query("""
                select scheme_code, nav_date, nav from marketdata.nav
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                """,
                statement -> {
                    setTexts(statement, 1, codes);
                    setTexts(statement, 2, dates);
                },
                row -> {
                    navs.put(new NavKey(row.getInt(1), row.getObject(2, LocalDate.class)), row.getBigDecimal(3));
                });
        return navs;
    }

    /** The earliest date with a stored NAV above zero, for those of the schemes that have one. */
    Map<Integer, LocalDate> firstPriceDates(Collection<Integer> schemeCodes) {
        String[] codes = schemeCodes.stream().map(String::valueOf).toArray(String[]::new);
        Map<Integer, LocalDate> dates = new HashMap<>();
        jdbc.query("""
                select scheme_code, min(nav_date) from marketdata.nav
                where nav > 0 and scheme_code = any (?::integer[])
                group by scheme_code
                """,
                statement -> setTexts(statement, 1, codes),
                row -> {
                    dates.put(row.getInt(1), row.getObject(2, LocalDate.class));
                });
        return dates;
    }

    void addFile(NavFile file, NavLayout source) {
        jdbc.update("""
                insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (sha256) do nothing
                """,
                file.sha256(), source.name(), file.url(), file.path(), file.sizeBytes(),
                file.fetchedAt().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC));
    }

    /** A latest file may update a scheme; a history file only adds those that are missing. */
    void addSchemes(Collection<NavRow> newestRows, NavLayout source) {
        String sql = ADD_SCHEME + (source == NavLayout.LATEST ? REPLACE_IF_AS_NEW : "nothing");
        batch(sql, newestRows, (statement, row) -> {
            statement.setInt(1, row.schemeCode());
            statement.setString(2, row.isinGrowth());
            statement.setString(3, row.isinReinvestment());
            statement.setString(4, row.name());
            statement.setString(5, row.plan());
            statement.setString(6, row.option());
            statement.setObject(7, row.date());
        });
    }

    /** Throws if a key is already stored, so that no value is passed over without being held. */
    void addNavs(Collection<NavRow> rows, String fileSha256) {
        int[][] added = batch("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number)
                values (?, ?, ?, ?, ?)
                on conflict (scheme_code, nav_date) do nothing
                """, rows, (statement, row) -> {
            statement.setInt(1, row.schemeCode());
            statement.setObject(2, row.date());
            statement.setBigDecimal(3, row.nav());
            statement.setString(4, fileSha256);
            statement.setInt(5, row.lineNumber());
        });
        if (Arrays.stream(added).flatMapToInt(Arrays::stream).anyMatch(count -> count == 0)) {
            throw new IllegalStateException("Another load stored NAVs from the same dates; load again");
        }
    }

    void addHeld(Collection<HeldLine> lines, String fileSha256, Instant heldAt) {
        var time = heldAt.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
        batch("""
                insert into marketdata.nav_held (file_sha256, line_number, raw_line, reason, held_at)
                values (?, ?, ?, ?, ?)
                on conflict (reason, raw_line) do nothing
                """, lines, (statement, line) -> {
            statement.setString(1, fileSha256);
            statement.setInt(2, line.lineNumber());
            statement.setString(3, cut(line.rawLine()));
            statement.setString(4, line.reason().text());
            statement.setObject(5, time);
        });
    }

    private <T> int[][] batch(String sql, Collection<T> rows, ParameterizedPreparedStatementSetter<T> setter) {
        return jdbc.batchUpdate(sql, rows, BATCH, setter);
    }

    private static void setTexts(PreparedStatement statement, int index, String[] values) throws SQLException {
        statement.setArray(index, statement.getConnection().createArrayOf("text", values));
    }

    private static String cut(String line) {
        return line.length() <= MAX_HELD_LINE ? line : line.substring(0, MAX_HELD_LINE);
    }
}
