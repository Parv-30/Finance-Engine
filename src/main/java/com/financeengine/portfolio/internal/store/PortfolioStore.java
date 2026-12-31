package com.financeengine.portfolio.internal.store;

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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The rows of the portfolio schema. */
@Repository
public class PortfolioStore {

    // Any fixed number: all that matters is that every portfolio write asks for the same one.
    private static final long WRITE_LOCK = 7_031_002L;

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
    }

    public void save(Sip sip) {
        jdbc.sql("update portfolio.sip set amount = ?, end_date = ? where id = ?")
                .params(sip.amount(), sip.endDate(), sip.id())
                .update();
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
    }

    /** A SIP's row for one due date. A date that already has its row is left as it is. */
    public void insertInstallment(Sip sip, LocalDate dueDate, TransactionStatus status) {
        jdbc.sql("""
                insert into portfolio.txn
                    (id, sip_id, due_date, scheme_code, kind, trade_date, amount, status,
                     created_at, updated_at)
                values (?, ?, ?, ?, 'BUY', ?, ?, ?, ?, ?)
                on conflict (sip_id, due_date) do nothing
                """)
                .params(UUID.randomUUID(), sip.id(), dueDate, sip.schemeCode(), dueDate, sip.amount(),
                        status.name(), now(), now())
                .update();
    }

    /** Writes the parts of a row that can change. */
    public void save(Transaction txn) {
        jdbc.sql("""
                update portfolio.txn
                set trade_date = ?, amount = ?, status = ?, units = ?, units_source = ?, nav = ?,
                    nav_date = ?, payment = ?, updated_at = ?
                where id = ?
                """)
                .params(txn.tradeDate(), txn.amount(), txn.status().name(), txn.units(),
                        name(txn.unitsSource()), txn.nav(), txn.navDate(), name(txn.payment()), now(), txn.id())
                .update();
    }

    public void delete(UUID transactionId) {
        jdbc.sql("delete from portfolio.txn where id = ?").param(transactionId).update();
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
