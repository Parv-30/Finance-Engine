package com.financeengine.portfolio.internal.service;

import static com.financeengine.portfolio.internal.service.Entries.require;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.api.PaymentStatus;
import com.financeengine.portfolio.api.HistoryPoint;
import com.financeengine.portfolio.api.NewSip;
import com.financeengine.portfolio.api.NewTransaction;
import com.financeengine.portfolio.api.Portfolio;
import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.PortfolioEntryNotFoundException;
import com.financeengine.portfolio.api.PortfolioSummary;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionChange;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Each change is one transaction, which also allots what it can. */
@Service
class JdbcPortfolio implements Portfolio {

    private static final String SELL_NOT_COVERED = "A sell would exceed the units held on its date";
    private static final String PAYMENT_NEEDED_BY_SELL =
            "A later sell uses the units from this payment. Correct or delete that sell first, then try again.";

    private final PortfolioStore store;
    private final NavHistory navs;
    private final Entries entries;
    private final Refresh refresh;
    private final Valuation valuation;
    private final Today today;
    private final TransactionTemplate transaction;

    JdbcPortfolio(PortfolioStore store, NavHistory navs, Entries entries, Refresh refresh, Valuation valuation,
            Today today, PlatformTransactionManager transactions) {
        this.store = store;
        this.navs = navs;
        this.entries = entries;
        this.refresh = refresh;
        this.valuation = valuation;
        this.today = today;
        this.transaction = new TransactionTemplate(transactions);
    }

    @Override
    public List<Sip> sips() {
        return store.sips();
    }

    @Override
    public Sip addSip(NewSip entry) {
        entries.amount(entry.amount());
        entries.dayOfMonth(entry.dayOfMonth());
        entries.sipDates(entry.startDate(), entry.endDate());
        entries.fundExists(entry.schemeCode());
        Sip sip = new Sip(UUID.randomUUID(), entry.schemeCode(), entry.amount(), entry.dayOfMonth(),
                entry.startDate(), entry.endDate());
        return inTransaction(() -> {
            navs.follow(sip.schemeCode());
            store.lockForWriting();
            store.insert(sip);
            refresh.run();
            return sip;
        });
    }

    @Override
    public Sip updateSip(UUID id, BigDecimal amount, LocalDate endDate) {
        entries.amount(amount);
        return inTransaction(() -> {
            store.lockForWriting();
            Sip old = store.sip(id)
                    .orElseThrow(() -> new PortfolioEntryNotFoundException("There is no such SIP"));
            entries.sipDates(old.startDate(), endDate);
            Sip changed = new Sip(id, old.schemeCode(), amount, old.dayOfMonth(), old.startDate(), endDate);
            settleBeforeToday(old, changed);
            store.save(changed);
            refresh.run();
            return changed;
        });
    }

    // A change applies from today: what fell due before is recorded as the SIP was, and the months it
    // had ended are not brought back by moving the end.
    private void settleBeforeToday(Sip old, Sip changed) {
        LocalDate yesterday = today.date().minusDays(1);
        refresh.createInstallments(old, yesterday);
        if (old.endDate() != null) {
            Refresh.due(changed, changed.endDate(), yesterday).stream()
                    .filter(date -> date.isAfter(old.endDate()))
                    .forEach(date -> store.insertInstallment(changed, date, TransactionStatus.SKIPPED));
        }
    }

    @Override
    public List<Transaction> transactions() {
        return store.transactions();
    }

    @Override
    public Transaction addTransaction(NewTransaction entry) {
        validate(entry);
        boolean entered = entry.units() != null;
        Transaction added = new Transaction(UUID.randomUUID(), null, null, entry.schemeCode(), entry.kind(),
                entry.tradeDate(), entry.amount(),
                entered ? TransactionStatus.ALLOTTED : TransactionStatus.PENDING, entry.units(),
                entered ? UnitsSource.ENTERED : null, null, null, null);
        return inTransaction(() -> {
            navs.follow(added.schemeCode());
            changeKeepingSellsCovered(added.schemeCode(), () -> store.insert(added));
            return stored(added.id());
        });
    }

    private void validate(NewTransaction entry) {
        require(entry.kind() != null, "A kind is required");
        require(entry.kind() == TransactionKind.BUY || entry.units() != null, "A sell needs its units");
        entries.amount(entry.amount());
        entries.tradeDate(entry.tradeDate());
        if (entry.units() != null) {
            entries.units(entry.units());
        }
        entries.fundExists(entry.schemeCode());
    }

    @Override
    public Transaction updateTransaction(UUID id, TransactionChange change) {
        if (change.amount() != null) {
            entries.amount(change.amount());
        }
        if (change.tradeDate() != null) {
            entries.tradeDate(change.tradeDate());
        }
        if (change.units() != null) {
            entries.units(change.units());
        }
        require(change.skipped() == null || change.payment() == null,
                "Send either skipped or payment, not both");
        return inTransaction(() -> {
            store.lockForWriting();
            int schemeCode = stored(id).schemeCode();
            boolean leftOut = change.payment() == PaymentStatus.FAILED || Boolean.TRUE.equals(change.skipped());
            changeKeepingSellsCovered(schemeCode, leftOut ? PAYMENT_NEEDED_BY_SELL : SELL_NOT_COVERED,
                    () -> store.save(changed(stored(id), change)));
            return stored(id);
        });
    }

    @Override
    public void confirmPayments(List<UUID> ids) {
        transaction.executeWithoutResult(status -> {
            store.lockForWriting();
            // every row is checked before the first is written
            List<Transaction> unanswered = ids.stream()
                    .distinct()
                    .map(this::confirmable)
                    .filter(row -> row.payment() != PaymentStatus.CONFIRMED)
                    .toList();
            TransactionChange confirm = new TransactionChange(null, null, null, null, PaymentStatus.CONFIRMED);
            unanswered.forEach(row -> store.save(changed(row, confirm)));
        });
    }

    private Transaction confirmable(UUID id) {
        Transaction row = stored(id);
        require(row.sipId() != null, "Only a SIP payment can be confirmed");
        if (row.status() == TransactionStatus.SKIPPED) {
            throw new PortfolioConflictException(
                    "A payment here has since failed or was skipped, so none was confirmed. "
                            + "See your payments under Entries on the Investments page.");
        }
        return row;
    }

    @Override
    public void deleteTransaction(UUID id) {
        transaction.executeWithoutResult(status -> {
            store.lockForWriting();
            Transaction old = stored(id);
            if (old.sipId() != null) {
                throw new PortfolioConflictException("A SIP's transaction is skipped, not deleted");
            }
            changeKeepingSellsCovered(old.schemeCode(), () -> store.delete(id));
        });
    }

    @Override
    public PortfolioSummary summary() {
        return valuation.summary();
    }

    @Override
    public List<HistoryPoint> history() {
        return valuation.history();
    }

    /** Refreshes before looking, so that only what this change does is judged. */
    private void changeKeepingSellsCovered(int schemeCode, Runnable change) {
        changeKeepingSellsCovered(schemeCode, SELL_NOT_COVERED, change);
    }

    private void changeKeepingSellsCovered(int schemeCode, String refusal, Runnable change) {
        refresh.run();
        List<Transaction> before = store.transactionsOf(schemeCode);
        change.run();
        refresh.run();
        SellCheck.require(before, store.transactionsOf(schemeCode), refusal);
    }

    /**
     * Units worked out from a price are dropped when the amount or the trade date changes, and the
     * refresh that follows works them out again.
     */
    static Transaction changed(Transaction old, TransactionChange change) {
        BigDecimal amount = change.amount() != null ? change.amount() : old.amount();
        LocalDate tradeDate = change.tradeDate() != null ? change.tradeDate() : old.tradeDate();
        boolean skipped = change.skipped() != null ? change.skipped() : old.status() == TransactionStatus.SKIPPED;
        PaymentStatus payment = old.payment();
        if (change.payment() != null) {
            if (old.sipId() == null) {
                throw new InvalidPortfolioEntryException("Only a SIP payment can be confirmed or marked failed");
            }
            payment = change.payment();
            skipped = payment == PaymentStatus.FAILED;
        } else if (change.skipped() != null
                && payment == (skipped ? PaymentStatus.CONFIRMED : PaymentStatus.FAILED)) {
            payment = null;
        }
        boolean stale = skipped || amount.compareTo(old.amount()) != 0 || !tradeDate.equals(old.tradeDate());

        BigDecimal units = old.units();
        UnitsSource source = old.unitsSource();
        BigDecimal nav = old.nav();
        LocalDate navDate = old.navDate();
        if (change.units() != null) {
            units = change.units();
            source = UnitsSource.ENTERED;
            nav = null;
            navDate = null;
        } else if (source == UnitsSource.NAV && stale) {
            units = null;
            source = null;
            nav = null;
            navDate = null;
        }
        TransactionStatus status = skipped ? TransactionStatus.SKIPPED
                : units != null ? TransactionStatus.ALLOTTED : TransactionStatus.PENDING;
        return new Transaction(old.id(), old.sipId(), old.dueDate(), old.schemeCode(), old.kind(), tradeDate,
                amount, status, units, source, nav, navDate, payment);
    }

    private Transaction stored(UUID id) {
        return store.transaction(id)
                .orElseThrow(() -> new PortfolioEntryNotFoundException("There is no such transaction"));
    }

    private <T> T inTransaction(Supplier<T> work) {
        return transaction.execute(status -> work.get());
    }
}
