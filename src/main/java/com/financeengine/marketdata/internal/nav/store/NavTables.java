package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.internal.nav.parse.HeldLine;
import com.financeengine.marketdata.internal.nav.parse.HoldReason;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.NavParser;
import com.financeengine.marketdata.internal.nav.parse.NavRow;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiConsumer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;
import org.springframework.jdbc.core.RowCallbackHandler;

/** The SQL of the NAV tables. */
final class NavTables {

    private static final int BATCH = 5_000;
    // Kept with each price. Raise it when the parser comes to read a line differently.
    private static final int READER_VERSION = 1;
    // A longer line would not fit in the index that keeps held rows unique.
    private static final int MAX_HELD_LINE = 500;

    private static final String ADD_SCHEME = """
            insert into marketdata.nav_scheme
                (scheme_code, isin_growth, isin_reinvestment, name, plan, option_name, latest_nav_date, category)
            values (?, ?, ?, ?, ?, ?, ?, ?)
            on conflict (scheme_code) do
            """;

    private static final String REPLACE_IF_AS_NEW = """
            update set isin_growth = excluded.isin_growth, isin_reinvestment = excluded.isin_reinvestment,
                name = excluded.name, plan = excluded.plan, option_name = excluded.option_name,
                latest_nav_date = excluded.latest_nav_date,
                category = coalesce(excluded.category, nav_scheme.category)
            where excluded.latest_nav_date >= nav_scheme.latest_nav_date
            """;

    private static final String HELD_ENTRIES = """
            select held.id, held.reason, held.file_sha256, held.line_number, held.raw_line, held.held_at,
                held.resolution, file.source
            from marketdata.nav_held as held
            join marketdata.nav_file as file on file.sha256 = held.file_sha256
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

    /** How many corrections the owner has made to the keys. */
    long changeCount(Collection<NavKey> keys) {
        long[] count = {0};
        queryByKey("""
                select scheme_code, nav_date from marketdata.nav_change
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                """, keys, row -> count[0]++);
        return count[0];
    }

    /**
     * The values the owner turned down, for those of the keys that have one: each replaced price, and
     * each price of a rejected conflict row.
     */
    Map<NavKey, Set<BigDecimal>> turnedDown(Collection<NavKey> keys) {
        Map<NavKey, Set<BigDecimal>> values = new HashMap<>();
        BiConsumer<NavKey, BigDecimal> add =
                // A TreeSet, so that 10.5 and 10.50 are the same value.
                (key, value) -> values.computeIfAbsent(key, any -> new TreeSet<>()).add(value);
        queryByKey("""
                select scheme_code, nav_date, old_nav from marketdata.nav_change
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                where old_nav is not null
                """, keys, row -> add.accept(key(row), row.getBigDecimal(3)));
        queryByKey("""
                select scheme_code, nav_date, raw_line, line_number, source from marketdata.nav_held
                join unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date) using (scheme_code, nav_date)
                join marketdata.nav_file on nav_file.sha256 = nav_held.file_sha256
                where resolution = 'REJECTED'
                """, keys, row -> {
            NavKey key = key(row);
            NavParser.row(NavLayout.valueOf(row.getString(5)), row.getInt(4), row.getString(3))
                    .ifPresent(line -> add.accept(key, line.nav()));
        });
        return values;
    }

    /** What is stored on either side of each key that has anything, in one query for them all. */
    Map<NavKey, StoredAround> storedAround(Collection<NavKey> keys) {
        Map<NavKey, StoredAround> around = new HashMap<>();
        String jump = """
                select %s(gap_date) from marketdata.nav_held
                where gap_scheme_code = wanted.scheme_code and gap_date %s wanted.nav_date and reason = '%s'
                """;
        String price = """
                select nav_date, nav from marketdata.nav
                where nav.scheme_code = wanted.scheme_code and nav.nav_date %s wanted.nav_date
                order by nav.nav_date %s
                limit 1
                """;
        queryByKey("""
                select wanted.scheme_code, wanted.nav_date, earlier.nav_date, earlier.nav, later.nav_date, later.nav,
                    (%s), (%s)
                from unnest(?::integer[], ?::date[]) as wanted (scheme_code, nav_date)
                left join lateral (%s) as earlier on true
                left join lateral (%s) as later on true
                """.formatted(
                        jump.formatted("max", "<", HoldReason.PRICE_JUMP.text()),
                        jump.formatted("min", ">", HoldReason.PRICE_JUMP.text()),
                        price.formatted("<", "desc"),
                        price.formatted(">", "asc")), keys, row -> {
            var found = new StoredAround(price(row, 3), price(row, 5), row.getObject(7, LocalDate.class),
                    row.getObject(8, LocalDate.class));
            if (found.earlier() != null || found.later() != null || found.lastJump() != null
                    || found.nextJump() != null) {
                around.put(key(row), found);
            }
        });
        return around;
    }

    /** The prices the owner rejected when they were held as jumps, for those of the keys that have one. */
    Map<NavKey, Set<BigDecimal>> rejectedJumps(Collection<NavKey> keys) {
        Map<NavKey, Set<BigDecimal>> values = new HashMap<>();
        queryByKey("""
                select gap_scheme_code, gap_date, raw_line, line_number, source from marketdata.nav_held
                join unnest(?::integer[], ?::date[]) as wanted (gap_scheme_code, gap_date)
                    using (gap_scheme_code, gap_date)
                join marketdata.nav_file on nav_file.sha256 = nav_held.file_sha256
                where resolution = 'REJECTED' and reason = '%s'
                """.formatted(HoldReason.PRICE_JUMP.text()), keys, row -> {
            NavKey key = key(row);
            NavParser.row(NavLayout.valueOf(row.getString(5)), row.getInt(4), row.getString(3))
                    .ifPresent(line -> values.computeIfAbsent(key, any -> new TreeSet<>()).add(line.nav()));
        });
        return values;
    }

    /**
     * The open rows, held for an unreadable NAV or a jump, that say they leave one of the keys without
     * a price.
     */
    List<HeldEntry> openGapPrices(Collection<NavKey> keys) {
        List<HeldEntry> entries = new ArrayList<>();
        queryByKey(HELD_ENTRIES + """
                join unnest(?::integer[], ?::date[]) as wanted (gap_scheme_code, gap_date)
                    using (gap_scheme_code, gap_date)
                where held.resolution is null and held.reason in ('%s', '%s')
                """.formatted(HoldReason.BAD_NAV.text(), HoldReason.PRICE_JUMP.text()), keys,
                row -> entries.add(toEntry(row, 0)));
        return entries;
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

    /** Whether only followed funds are to be stored from the file. */
    boolean isFollowedOnly(String fileSha256) {
        return jdbc.queryForList("select followed_only from marketdata.nav_file where sha256 = ?",
                Boolean.class, fileSha256).contains(true);
    }

    /** Whether Direct Growth funds are stored from the file as well as followed ones. */
    boolean isDirectGrowthToo(String fileSha256) {
        return jdbc.queryForList("select direct_growth_too from marketdata.nav_file where sha256 = ?",
                Boolean.class, fileSha256).contains(true);
    }

    Set<Integer> followedSchemes() {
        return new HashSet<>(jdbc.queryForList("select scheme_code from marketdata.followed_scheme", Integer.class));
    }

    /** Empty if there is no row with the id. */
    Optional<HeldEntry> heldEntry(long id) {
        return jdbc.query(HELD_ENTRIES + " where held.id = ?", NavTables::toEntry, id).stream().findFirst();
    }

    /** The open rows first, each group newest first. */
    List<HeldEntry> heldEntries(int limit) {
        return jdbc.query(HELD_ENTRIES + """
                 order by held.resolution is not null, held.held_at desc, held.id desc
                limit ?
                """, NavTables::toEntry, limit);
    }

    void resolve(long id, Resolution resolution, Instant at) {
        jdbc.update("update marketdata.nav_held set resolution = ?, resolved_at = ? where id = ?",
                resolution.name(), timestamp(at), id);
    }

    /** Rejects the rows of the key's conflict that are still undecided. */
    void rejectOpenConflicts(NavKey key, Instant at) {
        jdbc.update("""
                update marketdata.nav_held set resolution = 'REJECTED', resolved_at = ?
                where scheme_code = ? and nav_date = ? and resolution is null
                """, timestamp(at), key.schemeCode(), key.date());
    }

    /** Adds the fund if it is not stored yet, and leaves a stored one as it is. */
    void addMissingScheme(NavRow row) {
        addSchemes(List.of(row), NavLayout.HISTORY);
    }

    /** Only for the owner's decision: loads never replace a price. */
    void replaceNav(NavRow row, String fileSha256) {
        jdbc.update("""
                update marketdata.nav set nav = ?, file_sha256 = ?, line_number = ?, reader_version = ?
                where scheme_code = ? and nav_date = ?
                """, row.nav(), fileSha256, row.lineNumber(), READER_VERSION,
                row.schemeCode(), row.date());
    }

    void addChange(NavKey key, BigDecimal oldNav, BigDecimal newNav, long heldId, Instant at) {
        jdbc.update("""
                insert into marketdata.nav_change (scheme_code, nav_date, old_nav, new_nav, held_id, changed_at)
                values (?, ?, ?, ?, ?, ?)
                """, key.schemeCode(), key.date(), oldNav, newNav, heldId, timestamp(at));
    }

    /** A file that is already stored is left as it was. */
    void addFile(NavFile file, NavLayout source, boolean followedOnly, boolean directGrowthToo) {
        jdbc.update("""
                insert into marketdata.nav_file
                    (sha256, source, url, path, size_bytes, fetched_at, followed_only, direct_growth_too)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (sha256) do nothing
                """,
                file.sha256(), source.name(), file.url(), file.path(), file.sizeBytes(),
                file.fetchedAt().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC), followedOnly, directGrowthToo);
    }

    /**
     * A latest file may update a scheme; a history file only adds those that are missing. Only a
     * latest file sets a category.
     */
    void addSchemes(Collection<NavRow> newestRows, NavLayout source) {
        boolean latest = source == NavLayout.LATEST;
        String sql = ADD_SCHEME + (latest ? REPLACE_IF_AS_NEW : "nothing");
        batch(sql, newestRows, (statement, row) -> {
            statement.setInt(1, row.schemeCode());
            statement.setString(2, row.isinGrowth());
            statement.setString(3, row.isinReinvestment());
            statement.setString(4, row.name());
            statement.setString(5, row.plan());
            statement.setString(6, row.option());
            statement.setObject(7, row.date());
            statement.setString(8, latest ? row.category() : null);
        });
        if (latest) {
            fillMissingCategories(newestRows);
        }
    }

    // An older file, loaded again, may still name a category that the scheme lacks.
    private void fillMissingCategories(Collection<NavRow> rows) {
        List<NavRow> named = rows.stream().filter(row -> row.category() != null).toList();
        batch("update marketdata.nav_scheme set category = ? where scheme_code = ? and category is null",
                named, (statement, row) -> {
                    statement.setString(1, row.category());
                    statement.setInt(2, row.schemeCode());
                });
    }

    /** Throws if a key is already stored, so that no value is passed over without being held. */
    void addNavs(Collection<NavRow> rows, String fileSha256) {
        int[][] added = batch("""
                insert into marketdata.nav (scheme_code, nav_date, nav, file_sha256, line_number, reader_version)
                values (?, ?, ?, ?, ?, ?)
                on conflict (scheme_code, nav_date) do nothing
                """, rows, (statement, row) -> {
            statement.setInt(1, row.schemeCode());
            statement.setObject(2, row.date());
            statement.setBigDecimal(3, row.nav());
            statement.setString(4, fileSha256);
            statement.setInt(5, row.lineNumber());
            statement.setInt(6, READER_VERSION);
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

    private static StoredAround.Price price(ResultSet row, int column) throws SQLException {
        LocalDate date = row.getObject(column, LocalDate.class);
        return date == null ? null : new StoredAround.Price(date, row.getBigDecimal(column + 1));
    }

    private static NavKey key(ResultSet row) throws SQLException {
        return new NavKey(row.getInt(1), row.getObject(2, LocalDate.class));
    }

    private static HeldEntry toEntry(ResultSet row, int number) throws SQLException {
        String resolution = row.getString(7);
        return new HeldEntry(row.getLong(1), row.getString(2), row.getString(3), row.getInt(4), row.getString(5),
                row.getObject(6, OffsetDateTime.class).toInstant(),
                resolution == null ? null : Resolution.valueOf(resolution), NavLayout.valueOf(row.getString(8)));
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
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
