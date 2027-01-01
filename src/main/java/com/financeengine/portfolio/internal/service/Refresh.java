package com.financeengine.portfolio.internal.service;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.api.UnitsSource;
import com.financeengine.portfolio.internal.calc.AllotmentRules;
import com.financeengine.portfolio.internal.calc.SipDates;
import com.financeengine.portfolio.internal.config.PortfolioProperties;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Brings the rows up to date with the SIPs and the stored prices. It works from what is stored, not
 * from what changed, so running it again changes nothing and a missed event is made up by the next.
 */
@Component
class Refresh {

    private final PortfolioStore store;
    private final NavHistory navs;
    private final Today today;
    private final AllotmentRules rules;
    private final int maxDays;

    Refresh(PortfolioStore store, NavHistory navs, Today today, PortfolioProperties properties) {
        this.store = store;
        this.navs = navs;
        this.today = today;
        this.rules = new AllotmentRules(
                properties.stampDutyPercent(), properties.stampDutyFrom(), properties.unitDecimals());
        this.maxDays = properties.allotmentMaxDays();
    }

    /** Must run in a transaction. */
    void run() {
        store.lockForWriting();
        LocalDate now = today.date();
        store.sips().forEach(sip -> createInstallments(sip, now));
        store.purchasesPricedFromNav().forEach(this::allot);
    }

    void createInstallments(Sip sip, LocalDate upTo) {
        due(sip, sip.endDate(), upTo).forEach(
                date -> store.insertInstallment(sip, date, TransactionStatus.PENDING));
    }

    static List<LocalDate> due(Sip sip, LocalDate end, LocalDate upTo) {
        return SipDates.due(sip.dayOfMonth(), sip.startDate(), end, upTo);
    }

    private void allot(Transaction txn) {
        priceFor(txn)
                .filter(price -> differsFromRecorded(txn, price))
                .ifPresent(price -> store.recalculate(allotted(txn, price)));
    }

    // Once allotted, a history that has since become uncertain does not hide a correction of the
    // price the units came from.
    private Optional<NavPoint> priceFor(Transaction txn) {
        Optional<NavPoint> first = navs.allotmentNav(txn.schemeCode(), txn.tradeDate(), maxDays);
        if (first.isPresent() || txn.navDate() == null) {
            return first;
        }
        return navs.series(txn.schemeCode(), txn.navDate(), txn.navDate()).stream().findFirst();
    }

    private static boolean differsFromRecorded(Transaction txn, NavPoint price) {
        return txn.nav() == null
                || !price.date().equals(txn.navDate())
                || price.nav().compareTo(txn.nav()) != 0;
    }

    private Transaction allotted(Transaction txn, NavPoint price) {
        return new Transaction(txn.id(), txn.sipId(), txn.dueDate(), txn.schemeCode(), txn.kind(),
                txn.tradeDate(), txn.amount(), TransactionStatus.ALLOTTED,
                rules.units(txn.amount(), txn.tradeDate(), price.nav()), UnitsSource.NAV, price.nav(),
                price.date(), txn.payment());
    }
}
