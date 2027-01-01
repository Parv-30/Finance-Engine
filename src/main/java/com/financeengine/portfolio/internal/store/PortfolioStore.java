package com.financeengine.portfolio.internal.store;

import com.financeengine.portfolio.api.ChangeAction;
import com.financeengine.portfolio.api.EntryChange;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The rows of the portfolio schema. Every write of a SIP or a transaction goes through here and adds
 * to the change history, so it must run in a transaction: the change and its record stand or fall
 * together.
 */
@Repository
public class PortfolioStore {

    // Any fixed number: all that matters is that every portfolio write asks for the same one.
    private static final long WRITE_LOCK = 7_031_002L;

    private static final Pattern UNDERSCORED = Pattern.compile("_([a-z])");

    private final JdbcClient jdbc;
    private final Clock clock;

    PortfolioStore(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Holds other portfolio writes back until the caller's transaction ends, so that a relay pass and
     * a request never change the same rows from what they read before each other's change.
     */
    public void lockForWriting() {
        jdbc.sql("select pg_advisory_xact_lock(?)").param(WRITE_LOCK).query().listOfRows();
    }

    /** What was added under a request key, and what had been asked for. */
    public record CreateRequest(UUID entryId, String request) {
    }

    public Optional<CreateRequest> createRequest(UUID key) {
        return jdbc.sql("select entry_id, request from portfolio.create_request where request_key = ?")
                .param(key)
                .query((rs, row) -> new CreateRequest(rs.getObject("entry_id", UUID.class), rs.getString("request")))
                .optional();
    }

    public void rememberRequest(UUID key, UUID entryId, String request) {
        jdbc.sql("insert into portfolio.create_request (request_key, entry_id, request, created_at) "
                + "values (?, ?, ?, ?)")
                .params(key, entryId, request, now())
                .update();
    }

    public List<Sip> sips() {
        return jdbc.sql("select * from portfolio.sip order by created_at, id")
                .query((rs, row) -> sip(rs))
                .list();
    }

    public Optional<Sip> sip(UUID id) {
        return jdbc.sql("select * from portfolio.sip where id = ?")
                .param(id)
                .query((rs, row) -> sip(rs))
                .optional();
    }

    public void insert(Sip sip) {
        jdbc.sql("""
                insert into portfolio.sip
                    (id, scheme_code, amount, day_of_month, start_date, end_date, created_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """)
                .params(sip.id(), sip.schemeCode(), sip.amount(), sip.dayOfMonth(), sip.startDate(),
                        sip.endDate(), now())
                .update();
        record(Table.SIP, sip.id(), false, null);
    }

    public void save(Sip sip) {
        String before = snapshot(Table.SIP, sip.id());
        jdbc.sql("update portfolio.sip set amount = ?, end_date = ? where id = ?")
                .params(sip.amount(), sip.endDate(), sip.id())
                .update();
        record(Table.SIP, sip.id(), false, before);
    }

    public List<Transaction> transactions() {
        return jdbc.sql("select * from portfolio.txn order by trade_date, created_at, id")
                .query((rs, row) -> transaction(rs))
                .list();
    }

    public List<Transaction> transactionsOf(int schemeCode) {
        return jdbc.sql("select * from portfolio.txn where scheme_code = ? order by trade_date, created_at, id")
                .param(schemeCode)
                .query((rs, row) -> transaction(rs))
                .list();
    }

    /** The purchases whose units come from a price, or are still waiting for one. */
    public List<Transaction> purchasesPricedFromNav() {
        return jdbc.sql("""
                select * from portfolio.txn
                where kind = 'BUY' and (status = 'PENDING' or (status = 'ALLOTTED' and units_source = 'NAV'))
                order by trade_date, id
                """)
                .query((rs, row) -> transaction(rs))
                .list();
    }

    public Optional<Transaction> transaction(UUID id) {
        return jdbc.sql("select * from portfolio.txn where id = ?")
                .param(id)
                .query((rs, row) -> transaction(rs))
                .optional();
    }

    public void insert(Transaction txn) {
        jdbc.sql("""
                insert into portfolio.txn
                    (id, sip_id, due_date, scheme_code, kind, trade_date, amount, status, units,
                     units_source, nav, nav_date, payment, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)
                .params(txn.id(), txn.sipId(), txn.dueDate(), txn.schemeCode(), txn.kind().name(),
                        txn.tradeDate(), txn.amount(), txn.status().name(), txn.units(),
                        name(txn.unitsSource()), txn.nav(), txn.navDate(), name(txn.payment()), now(), now())
                .update();
        record(Table.TRANSACTION, txn.id(), false, null);
    }

    /** A SIP's row for one due date. A date that already has its row is left as it is. */
    public void insertInstallment(Sip sip, LocalDate dueDate, TransactionStatus status) {
        UUID id = UUID.randomUUID();
        int added = jdbc.sql("""
                insert into portfolio.txn
                    (id, sip_id, due_date, scheme_code, kind, trade_date, amount, status,
                     created_at, updated_at)
                values (?, ?, ?, ?, 'BUY', ?, ?, ?, ?, ?)
                on conflict (sip_id, due_date) do nothing
                """)
                .params(id, sip.id(), dueDate, sip.schemeCode(), dueDate, sip.amount(),
                        status.name(), now(), now())
                .update();
        if (added == 1) {
            record(Table.TRANSACTION, id, true, null);
        }
    }

    /** Writes the parts of a row that can change, as the owner's change. */
    public void save(Transaction txn) {
        write(txn, false);
    }

    /** The same write when the application worked the units out again from a price. */
    public void recalculate(Transaction txn) {
        write(txn, true);
    }

    private void write(Transaction txn, boolean automatic) {
        String before = snapshot(Table.TRANSACTION, txn.id());
        jdbc.sql("""
                update portfolio.txn
                set trade_date = ?, amount = ?, status = ?, units = ?, units_source = ?, nav = ?,
                    nav_date = ?, payment = ?, updated_at = ?
                where id = ?
                """)
                .params(txn.tradeDate(), txn.amount(), txn.status().name(), txn.units(),
                        name(txn.unitsSource()), txn.nav(), txn.navDate(), name(txn.payment()), now(), txn.id())
                .update();
        record(Table.TRANSACTION, txn.id(), automatic, before);
    }

    public void delete(UUID transactionId) {
        String before = snapshot(Table.TRANSACTION, transactionId);
        jdbc.sql("delete from portfolio.txn where id = ?").param(transactionId).update();
        record(Table.TRANSACTION, transactionId, false, before);
    }

    /** Oldest first. */
    public List<EntryChange> changesOf(UUID entryId) {
        return jdbc.sql("""
                select action, automatic, changed_at, before::text as before, after::text as after
                from portfolio.change_log where entry_id = ? order by id
                """)
                .param(entryId)
                .query((rs, row) -> new Logged(ChangeAction.valueOf(rs.getString("action")),
                        rs.getBoolean("automatic"), rs.getObject("changed_at", OffsetDateTime.class),
                        rs.getString("before"), rs.getString("after")))
                .list()
                .stream()
                .map(logged -> new EntryChange(logged.at().toInstant(), logged.action(), logged.automatic(),
                        fields(logged.before()), fields(logged.after())))
                .toList();
    }

    private record Logged(ChangeAction action, boolean automatic, OffsetDateTime at, String before, String after) {
    }

    private enum Table {
        SIP("portfolio.sip"),
        TRANSACTION("portfolio.txn");

        private final String name;

        Table(String name) {
            this.name = name;
        }
    }

    // The times of writing are left out, so that a write which changes nothing is not recorded.
    private String snapshot(Table table, UUID id) {
        return jdbc.sql("select (to_jsonb(t) - 'id' - 'created_at' - 'updated_at')::text from " + table.name
                + " t where id = ?")
                .param(id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    // The database compares the two, as jsonb: to it 1000 and 1000.00 are the same, to a string they are not.
    private void record(Table table, UUID id, boolean automatic, String before) {
        String after = snapshot(table, id);
        ChangeAction action = before == null ? ChangeAction.CREATED
                : after == null ? ChangeAction.DELETED : ChangeAction.CHANGED;
        jdbc.sql("""
                insert into portfolio.change_log
                    (entry_id, entry_type, action, automatic, before, after, changed_at)
                select ?, ?, ?, ?, entry.before, entry.after, ?
                from (select cast(? as jsonb) as before, cast(? as jsonb) as after) entry
                where entry.before is distinct from entry.after
                """)
                .params(id, table.name(), action.name(), automatic, now(), before, after)
                .update();
    }

    /** The database's column names, as the names the rest of the application uses. */
    private Map<String, String> fields(String json) {
        if (json == null) {
            return null;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        jdbc.sql("select key, value from jsonb_each_text(cast(? as jsonb))")
                .param(json)
                .query(rs -> {
                    String name = UNDERSCORED.matcher(rs.getString("key"))
                            .replaceAll(found -> found.group(1).toUpperCase(Locale.ROOT));
                    fields.put(name, rs.getString("value"));
                });
        return fields;
    }

    private OffsetDateTime now() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    private static String name(Enum<?> value) {
        return value == null ? null : value.name();
    }

    private static Sip sip(ResultSet rs) throws SQLException {
        return new Sip(rs.getObject("id", UUID.class), rs.getInt("scheme_code"), rs.getBigDecimal("amount"),
                rs.getInt("day_of_month"), rs.getObject("start_date", LocalDate.class),
                rs.getObject("end_date", LocalDate.class));
    }

    private static Transaction transaction(ResultSet rs) throws SQLException {
        String source = rs.getString("units_source");
        String payment = rs.getString("payment");
        return new Transaction(rs.getObject("id", UUID.class), rs.getObject("sip_id", UUID.class),
                rs.getObject("due_date", LocalDate.class), rs.getInt("scheme_code"),
                TransactionKind.valueOf(rs.getString("kind")), rs.getObject("trade_date", LocalDate.class),
                rs.getBigDecimal("amount"), TransactionStatus.valueOf(rs.getString("status")),
                rs.getBigDecimal("units"), source == null ? null : UnitsSource.valueOf(source),
                rs.getBigDecimal("nav"), rs.getObject("nav_date", LocalDate.class),
                payment == null ? null : PaymentStatus.valueOf(payment));
    }
}
