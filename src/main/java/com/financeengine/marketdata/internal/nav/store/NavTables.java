package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import org.springframework.jdbc.core.RowCallbackHandler;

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
        Map<NavKey, BigDecimal> navs = new HashMap<>();
        queryByKey("""
                select scheme_code, nav_date, nav from marketdata.nav
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                """, keys, row -> {
            navs.put(key(row), row.getBigDecimal(3));
        });
        return navs;
    }

    /** Those of the keys for which a held row records conflicting prices. */
    Set<NavKey> recordedConflicts(Collection<NavKey> keys) {
        Set<NavKey> conflicts = new HashSet<>();
        queryByKey("""
                select scheme_code, nav_date from marketdata.nav_held
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                """, keys, row -> {
            conflicts.add(key(row));
        });
        return conflicts;
    }

    /** Keeps other writers of held rows out until the transaction ends. Readers are not blocked. */
    void lockHeld() {
        jdbc.execute("lock table marketdata.nav_held in exclusive mode");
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
        insertHeld(lines.stream()
                .map(NavTables::toHeld)
                .toList(), fileSha256, heldAt);
    }

    private static Held toHeld(HeldLine line) {
        if (line.schemeCode() == null) {
            return new Held(line.lineNumber(), cut(line.rawLine()), line.reason(), null, null);
        }
        var gap = new NavKey(line.schemeCode(), line.date());
        return new Held(line.lineNumber(), cutKeepingKey(line.rawLine(), gap), line.reason(), null, gap);
    }

    /** Holds rows of blocked keys, which is what records each key's conflict. */
    void addConflicts(Collection<NavRow> rows, String fileSha256, Instant heldAt) {
        insertHeld(rows.stream()
                .map(row -> new Held(row.lineNumber(), cutKeepingKey(row.rawLine(), NavKey.of(row)),
                        HoldReason.CONFLICTING_PRICES, NavKey.of(row), null))
                .toList(), fileSha256, heldAt);
    }

    private void insertHeld(Collection<Held> rows, String fileSha256, Instant heldAt) {
        var time = heldAt.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
        batch("""
                insert into marketdata.nav_held
                    (file_sha256, line_number, raw_line, reason, held_at, scheme_code, nav_date,
                     gap_scheme_code, gap_date)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (reason, raw_line) do nothing
                """, rows, (statement, row) -> {
            statement.setString(1, fileSha256);
            statement.setInt(2, row.lineNumber());
            statement.setString(3, row.text());
            statement.setString(4, row.reason().text());
            statement.setObject(5, time);
            setKey(statement, 6, row.conflict());
            setKey(statement, 8, row.gap());
        });
    }

    /** Sets the scheme code at the index and the date after it, both null without a key. */
    private static void setKey(PreparedStatement statement, int index, NavKey key) throws SQLException {
        statement.setObject(index, key == null ? null : key.schemeCode(), Types.INTEGER);
        statement.setObject(index + 1, key == null ? null : key.date(), Types.DATE);
    }

    private void queryByKey(String sql, Collection<NavKey> keys, RowCallbackHandler onRow) {
        String[] codes = keys.stream().map(key -> Integer.toString(key.schemeCode())).toArray(String[]::new);
        String[] dates = keys.stream().map(key -> key.date().toString()).toArray(String[]::new);
        jdbc.query(sql, statement -> {
            setTexts(statement, 1, codes);
            setTexts(statement, 2, dates);
        }, onRow);
    }

    private static NavKey key(ResultSet row) throws SQLException {
        return new NavKey(row.getInt(1), row.getObject(2, LocalDate.class));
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

    // Lines that differ only past the cut would be kept once, losing the record of the second key.
    private static String cutKeepingKey(String line, NavKey navKey) {
        if (line.length() <= MAX_HELD_LINE) {
            return line;
        }
        String key = " [" + navKey.schemeCode() + " " + navKey.date() + "]";
        return line.substring(0, MAX_HELD_LINE - key.length()) + key;
    }

    /**
     * A row of nav_held.
     *
     * @param conflict the key of a conflict, which stops a price being stored for it; else null
     * @param gap the fund and date that the row may leave without a price; else null
     */
    private record Held(int lineNumber, String text, HoldReason reason, NavKey conflict, NavKey gap) {
    }
}
