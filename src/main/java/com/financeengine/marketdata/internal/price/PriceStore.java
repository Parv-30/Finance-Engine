package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.NewCorporateAction;
import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.Resolution;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The SQL of the price, held line, price change and corporate action tables. */
final class PriceStore {

    private static final int MAX_HELD_LINE = 500;
    private static final String ACTIONS = """
            select id, isin, ex_date, kind, ratio_from, ratio_to, new_isin, factor, source_url, recorded_at,
                cancelled_at
            from marketdata.corporate_action
            """;

    private static final String HELD = """
            select id, reason, file_sha256, file_name, line_number, raw_line, held_at, resolution, isin,
                trade_date, close
            from marketdata.price_held
            """;

    private final JdbcClient jdbc;

    PriceStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** False, changing nothing, if a price is already stored for the ISIN and date. */
    boolean addPrice(PriceRow row, String fileSha256, Instant at) {
        return jdbc.sql("""
                insert into marketdata.price (isin, trade_date, close, file_sha256, line_number, recorded_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (isin, trade_date) do nothing
                """)
                .params(row.isin(), row.date(), row.close(), fileSha256, row.lineNumber(), timestamp(at))
                .update() == 1;
    }

    Optional<StoredPrice> stored(String isin, LocalDate date) {
        return jdbc.sql("""
                select close, file_sha256, line_number, recorded_at from marketdata.price
                where isin = ? and trade_date = ?
                """)
                .params(isin, date)
                .query((row, number) -> new StoredPrice(row.getBigDecimal(1), row.getString(2), row.getInt(3),
                        instant(row, 4)))
                .optional();
    }

    /** Only for the owner's decision: imports never replace a price. */
    void replacePrice(PriceRow row, String fileSha256, Instant at) {
        jdbc.sql("""
                update marketdata.price set close = ?, file_sha256 = ?, line_number = ?, recorded_at = ?
                where isin = ? and trade_date = ?
                """)
                .params(row.close(), fileSha256, row.lineNumber(), timestamp(at), row.isin(), row.date())
                .update();
    }

    /** @param old null if no price was stored */
    void addChange(PriceRow row, StoredPrice old, long heldId, Instant at) {
        jdbc.sql("""
                insert into marketdata.price_change
                    (isin, trade_date, old_close, old_file_sha256, old_line_number, old_recorded_at, new_close,
                     held_id, changed_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(row.isin(), row.date(), old == null ? null : old.close(),
                        old == null ? null : old.fileSha256(), old == null ? null : old.lineNumber(),
                        old == null ? null : timestamp(old.recordedAt()), row.close(), heldId, timestamp(at))
                .update();
    }

    /** The values the owner has replaced or rejected for the ISIN and date. */
    List<BigDecimal> turnedDown(String isin, LocalDate date) {
        return jdbc.sql("""
                select old_close from marketdata.price_change
                where isin = :isin and trade_date = :date and old_close is not null
                union all
                select close from marketdata.price_held
                where isin = :isin and trade_date = :date and resolution = 'REJECTED'
                """)
                .param("isin", isin)
                .param("date", date)
                .query(BigDecimal.class)
                .list();
    }

    /** Keeps imports and decisions taking turns until the transaction ends. Readers are not blocked. */
    void lockHeld() {
        jdbc.sql("lock table marketdata.price_held in exclusive mode").update();
    }

    /**
     * A line of a file already held for the same reason is left as it was.
     *
     * @param resolution null to leave the row open
     */
    void hold(HeldPriceLine line, String fileSha256, String fileName, Resolution resolution, Instant at) {
        // The database takes no NUL character in text.
        String raw = line.rawLine().replace('\0', '\uFFFD');
        PriceRow price = line.price();
        jdbc.sql("""
                insert into marketdata.price_held (file_sha256, file_name, line_number, raw_line, reason, held_at,
                    isin, trade_date, close, resolution, resolved_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (file_sha256, line_number, reason) do nothing
                """)
                .params(fileSha256, fileName, line.lineNumber(),
                        raw.substring(0, Math.min(raw.length(), MAX_HELD_LINE)), line.reason(), timestamp(at),
                        price == null ? null : price.isin(), price == null ? null : price.date(),
                        price == null ? null : price.close(), resolution == null ? null : resolution.name(),
                        resolution == null ? null : timestamp(at))
                .update();
    }

    /** The open rows first, each group newest first. */
    List<HeldEntry> heldEntries(int limit) {
        return jdbc.sql(HELD + " order by resolution is not null, held_at desc, id desc limit ?")
                .param(limit)
                .query(PriceStore::toHeld)
                .list();
    }

    Optional<HeldEntry> heldEntry(long id) {
        return jdbc.sql(HELD + " where id = ?").param(id).query(PriceStore::toHeld).optional();
    }

    void resolve(long id, Resolution resolution, Instant at) {
        jdbc.sql("update marketdata.price_held set resolution = ?, resolved_at = ? where id = ?")
                .params(resolution.name(), timestamp(at), id)
                .update();
    }

    /** Rejects the still open lines of a conflict in a file for the ISIN and date. */
    void rejectOpenConflicts(String isin, LocalDate date, Instant at) {
        jdbc.sql("""
                update marketdata.price_held set resolution = 'REJECTED', resolved_at = ?
                where isin = ? and trade_date = ? and reason = ? and resolution is null
                """)
                .params(timestamp(at), isin, date, HeldPriceLine.CONFLICTING_IN_FILE)
                .update();
    }

    List<Price> closes(List<String> isins, LocalDate upTo) {
        if (isins.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("""
                select trade_date, close from marketdata.price
                where isin in (:isins) and trade_date <= :upTo
                order by trade_date, isin
                """)
                .param("isins", isins)
                .param("upTo", upTo)
                .query((row, number) -> new Price(row.getObject(1, LocalDate.class), row.getBigDecimal(2)))
                .list();
    }

    List<CorporateAction> actions(List<String> isins) {
        if (isins.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(ACTIONS + " where isin in (:isins) order by ex_date, id")
                .param("isins", isins)
                .query(PriceStore::toAction)
                .list();
    }

    Optional<CorporateAction> action(long id) {
        return jdbc.sql(ACTIONS + " where id = ?").param(id).query(PriceStore::toAction).optional();
    }

    Optional<CorporateAction> actionInForce(String isin, LocalDate exDate, ActionKind kind) {
        return jdbc.sql(ACTIONS + " where isin = ? and ex_date = ? and kind = ? and cancelled_at is null")
                .params(isin, exDate, kind.name())
                .query(PriceStore::toAction)
                .optional();
    }

    /** Empty, adding nothing, if an action of the kind is in force for the ISIN and date. */
    Optional<Long> addAction(NewCorporateAction action, Instant at) {
        return jdbc.sql("""
                insert into marketdata.corporate_action
                    (isin, ex_date, kind, ratio_from, ratio_to, new_isin, factor, source_url, recorded_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (isin, ex_date, kind) where cancelled_at is null do nothing
                returning id
                """)
                .params(action.isin(), action.exDate(), action.kind().name(), action.ratioFrom(), action.ratioTo(),
                        action.newIsin(), action.factor(), action.sourceUrl(), timestamp(at))
                .query(Long.class)
                .optional();
    }

    void cancel(long id, Instant at) {
        jdbc.sql("update marketdata.corporate_action set cancelled_at = ? where id = ? and cancelled_at is null")
                .params(timestamp(at), id)
                .update();
    }

    private static HeldEntry toHeld(ResultSet row, int number) throws SQLException {
        String resolution = row.getString(8);
        String isin = row.getString(9);
        PriceRow price = isin == null ? null : new PriceRow(isin, row.getObject(10, LocalDate.class),
                row.getBigDecimal(11), row.getInt(5), row.getString(6));
        return new HeldEntry(row.getLong(1), row.getString(2), row.getString(3), row.getString(4), row.getInt(5),
                row.getString(6), instant(row, 7), resolution == null ? null : Resolution.valueOf(resolution), price);
    }

    private static CorporateAction toAction(ResultSet row, int number) throws SQLException {
        return new CorporateAction(row.getLong(1), row.getString(2), row.getObject(3, LocalDate.class),
                ActionKind.valueOf(row.getString(4)), row.getBigDecimal(5), row.getBigDecimal(6), row.getString(7),
                row.getBigDecimal(8), row.getString(9), instant(row, 10), instant(row, 11));
    }

    private static Instant instant(ResultSet row, int column) throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    }
}
