package com.financeengine.portfolio.internal.alerts;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.marketdata.api.Scheme;
import com.financeengine.portfolio.api.FundFall;
import com.financeengine.portfolio.api.PortfolioAlerts;
import com.financeengine.portfolio.api.StuckPurchase;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.internal.config.PortfolioProperties;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
class StoredPortfolioAlerts implements PortfolioAlerts {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PortfolioStore store;
    private final NavHistory navs;
    private final Clock clock;
    private final PortfolioProperties properties;

    StoredPortfolioAlerts(PortfolioStore store, NavHistory navs, Clock clock, PortfolioProperties properties) {
        this.store = store;
        this.navs = navs;
        this.clock = clock;
        this.properties = properties;
    }

    // A held fund with no price in the days has nothing to compare; the caller reports such funds.
    @Override
    public List<FundFall> falls(BigDecimal percent, int days) {
        LocalDate today = today();
        return heldFunds().stream()
                .flatMap(code -> fall(code, percent, navs.series(code, today.minusDays(days), today)).stream())
                .toList();
    }

    @Override
    public List<StuckPurchase> stuck(int days) {
        LocalDate oldestAllowed = today().minusDays(days);
        return store.transactions().stream()
                .filter(row -> row.sipId() != null && row.status() == TransactionStatus.PENDING)
                .filter(row -> row.tradeDate().isBefore(oldestAllowed))
                .map(row -> new StuckPurchase(row.id(), row.schemeCode(), name(row.schemeCode()),
                        row.tradeDate(), row.amount(), why(row)))
                .toList();
    }

    private StuckPurchase.Why why(Transaction row) {
        if (!navs.historyComplete(row.schemeCode(), row.tradeDate())) {
            return StuckPurchase.Why.HISTORY_NOT_LOADED;
        }
        return navs.allotmentNav(row.schemeCode(), row.tradeDate(), properties.allotmentMaxDays()).isEmpty()
                ? StuckPurchase.Why.PRICE_NOT_CERTAIN
                : StuckPurchase.Why.UNEXPLAINED;
    }

    private List<Integer> heldFunds() {
        Map<Integer, BigDecimal> units = store.transactions().stream()
                .filter(row -> row.status() == TransactionStatus.ALLOTTED)
                .collect(Collectors.toMap(Transaction::schemeCode,
                        row -> row.kind() == TransactionKind.BUY ? row.units() : row.units().negate(),
                        BigDecimal::add, TreeMap::new));
        return units.entrySet().stream()
                .filter(entry -> entry.getValue().signum() > 0)
                .map(Map.Entry::getKey)
                .toList();
    }

    private Optional<FundFall> fall(int code, BigDecimal percent, List<NavPoint> series) {
        if (series.isEmpty()) {
            return Optional.empty();
        }
        NavPoint latest = series.getLast();
        // of equal highs the latest one, as it says how recently the price was there
        NavPoint highest = series.stream()
                .reduce((high, point) -> point.nav().compareTo(high.nav()) >= 0 ? point : high)
                .orElseThrow();
        BigDecimal drop = highest.nav().subtract(latest.nav()).multiply(HUNDRED);
        // compared before rounding, so that a shade less than the percent is not rounded up to it
        if (highest.nav().signum() <= 0 || drop.compareTo(percent.multiply(highest.nav())) < 0) {
            return Optional.empty();
        }
        return Optional.of(new FundFall(code, name(code), highest.nav(), highest.date(), latest.nav(),
                latest.date(), drop.divide(highest.nav(), 2, RoundingMode.HALF_UP)));
    }

    private String name(int code) {
        return navs.scheme(code).map(Scheme::name).orElse("fund " + code);
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), properties.zone());
    }
}
