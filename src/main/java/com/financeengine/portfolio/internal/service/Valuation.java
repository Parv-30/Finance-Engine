package com.financeengine.portfolio.internal.service;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.portfolio.api.Figures;
import com.financeengine.portfolio.api.FundSummary;
import com.financeengine.portfolio.api.HistoryPoint;
import com.financeengine.portfolio.api.NoReturnReason;
import com.financeengine.portfolio.api.PortfolioSummary;
import com.financeengine.portfolio.api.Sip;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import com.financeengine.portfolio.internal.calc.FundHoldings;
import com.financeengine.portfolio.internal.calc.Performance;
import com.financeengine.portfolio.internal.calc.Trade;
import com.financeengine.portfolio.internal.config.PortfolioProperties;
import com.financeengine.portfolio.internal.store.PortfolioStore;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** The figures shown to the owner, worked out from the rows and the stored prices at each request. */
@Component
class Valuation {

    private final PortfolioStore store;
    private final NavHistory navs;
    private final Today today;
    private final int maxDays;

    Valuation(PortfolioStore store, NavHistory navs, Today today, PortfolioProperties properties) {
        this.store = store;
        this.navs = navs;
        this.today = today;
        this.maxDays = properties.allotmentMaxDays();
    }

    private record Fund(int schemeCode, List<Trade> trades, BigDecimal pending, Optional<NavPoint> latest,
            List<UUID> shortSells) {

        /** Units held with no price cannot be valued; none held are worth nothing without one. */
        boolean valued() {
            return latest.isPresent() || unitsHeld(trades).signum() == 0;
        }
    }

    PortfolioSummary summary() {
        Map<Integer, List<Transaction>> rows = rowsByFund();
        store.sips().stream().map(Sip::schemeCode).forEach(code -> rows.putIfAbsent(code, List.of()));
        List<Fund> funds = rows.entrySet().stream()
                .map(entry -> fund(entry.getKey(), entry.getValue()))
                .toList();
        return new PortfolioSummary(funds.stream().map(this::summaryOf).toList(), figures(funds),
                unconfirmed(rows.values().stream().flatMap(List::stream).toList()));
    }

    private static PortfolioSummary.Unconfirmed unconfirmed(List<Transaction> rows) {
        List<Transaction> unanswered = rows.stream()
                .filter(row -> row.sipId() != null && row.status() == TransactionStatus.ALLOTTED
                        && row.payment() == null)
                .toList();
        BigDecimal amount = unanswered.stream()
                .map(Transaction::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return new PortfolioSummary.Unconfirmed(amount, unanswered.stream().map(Transaction::id).toList());
    }

    List<HistoryPoint> history() {
        Map<Integer, List<Trade>> trades = new TreeMap<>();
        rowsByFund().forEach((code, rows) -> {
            List<Trade> allotted = trades(rows);
            if (!allotted.isEmpty()) {
                trades.put(code, allotted);
            }
        });
        Map<Integer, NavigableMap<LocalDate, BigDecimal>> prices = new TreeMap<>();
        trades.forEach((code, allotted) -> prices.put(code, prices(code, firstDate(allotted))));
        return points(trades, prices);
    }

    private List<HistoryPoint> points(Map<Integer, List<Trade>> trades,
            Map<Integer, NavigableMap<LocalDate, BigDecimal>> prices) {
        if (trades.isEmpty()) {
            return List.of();
        }
        LocalDate start = trades.values().stream().map(Valuation::firstDate).min(LocalDate::compareTo)
                .orElseThrow();
        TreeSet<LocalDate> dates = new TreeSet<>();
        prices.values().forEach(series -> dates.addAll(series.tailMap(start, true).keySet()));
        List<HistoryPoint> points = new ArrayList<>();
        dates.forEach(date -> point(date, trades, prices).ifPresent(points::add));
        return points;
    }

    /** Empty if no held fund has a price that day, or one of them has none recent enough. */
    private Optional<HistoryPoint> point(LocalDate date, Map<Integer, List<Trade>> trades,
            Map<Integer, NavigableMap<LocalDate, BigDecimal>> prices) {
        BigDecimal invested = BigDecimal.ZERO.setScale(2);
        BigDecimal value = BigDecimal.ZERO.setScale(2);
        boolean priced = false;
        for (var fund : trades.entrySet()) {
            List<Trade> until = fund.getValue().stream().filter(trade -> !trade.date().isAfter(date)).toList();
            invested = invested.add(bought(until));
            BigDecimal units = unitsHeld(until);
            if (units.signum() == 0) {
                continue;
            }
            var price = prices.get(fund.getKey()).floorEntry(date);
            if (price == null || price.getKey().isBefore(date.minusDays(maxDays))) {
                return Optional.empty();
            }
            priced |= price.getKey().equals(date);
            value = value.add(units.multiply(price.getValue()).setScale(2, RoundingMode.HALF_UP));
        }
        return priced ? Optional.of(new HistoryPoint(date, invested, value)) : Optional.empty();
    }

    private NavigableMap<LocalDate, BigDecimal> prices(int schemeCode, LocalDate firstTrade) {
        NavigableMap<LocalDate, BigDecimal> prices = new TreeMap<>();
        navs.series(schemeCode, firstTrade.minusDays(maxDays), today.date())
                .forEach(point -> prices.put(point.date(), point.nav()));
        return prices;
    }

    private Map<Integer, List<Transaction>> rowsByFund() {
        return store.transactions().stream()
                .collect(Collectors.groupingBy(Transaction::schemeCode, TreeMap::new, Collectors.toList()));
    }

    private Fund fund(int schemeCode, List<Transaction> rows) {
        BigDecimal pending = rows.stream()
                .filter(row -> row.status() == TransactionStatus.PENDING)
                .map(Transaction::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Fund(schemeCode, trades(rows), pending, navs.latest(schemeCode),
                SellCheck.shortSells(rows));
    }

    private static List<Trade> trades(List<Transaction> rows) {
        return rows.stream()
                .filter(row -> row.status() == TransactionStatus.ALLOTTED)
                .map(row -> new Trade(row.kind() == TransactionKind.BUY ? Trade.Kind.BUY : Trade.Kind.SELL,
                        row.tradeDate(), row.amount(), row.units(), row.navDate()))
                .toList();
    }

    private static LocalDate firstDate(List<Trade> trades) {
        return trades.stream().map(Trade::date).min(LocalDate::compareTo).orElseThrow();
    }

    private static BigDecimal bought(List<Trade> trades) {
        return trades.stream()
                .filter(trade -> trade.kind() == Trade.Kind.BUY)
                .map(Trade::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal unitsHeld(List<Trade> trades) {
        return trades.stream()
                .map(trade -> trade.kind() == Trade.Kind.BUY ? trade.units() : trade.units().negate())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private FundSummary summaryOf(Fund fund) {
        return new FundSummary(fund.schemeCode(), unitsHeld(fund.trades()),
                fund.latest().map(NavPoint::date).orElse(null), figures(List.of(fund)), fund.shortSells());
    }

    private Figures figures(Collection<Fund> funds) {
        boolean valued = funds.stream().allMatch(Fund::valued);
        Performance performance = Performance.combined(holdings(funds), maxDays);
        BigDecimal pending = funds.stream().map(Fund::pending).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (!valued) {
            return new Figures(performance.invested(), performance.withdrawn(), null, null, null, false, pending,
                    NoReturnReason.NO_PRICE);
        }
        var xirr = performance.xirr();
        return new Figures(performance.invested(), performance.withdrawn(), performance.value(),
                performance.gain(), xirr == null ? null : xirr.percent(),
                xirr != null && xirr.shortPeriod(), pending, performance.noReturn());
    }

    // Several funds need earlier prices too, to find a date they share.
    private List<FundHoldings> holdings(Collection<Fund> funds) {
        List<Fund> traded = funds.stream().filter(fund -> !fund.trades().isEmpty()).toList();
        LocalDate newest = traded.stream()
                .filter(Valuation::held)
                .flatMap(fund -> fund.latest().stream())
                .map(NavPoint::date)
                .max(LocalDate::compareTo)
                .orElse(null);
        boolean several = traded.stream().filter(Valuation::held).count() > 1;
        return traded.stream()
                .map(fund -> several && newest != null && held(fund) && fund.latest().isPresent()
                        ? withEarlierPrices(fund, newest) : holdings(fund))
                .toList();
    }

    private static boolean held(Fund fund) {
        return unitsHeld(fund.trades()).signum() != 0;
    }

    // A shared date is at most maxDays behind the newest price, and its price at most maxDays older.
    private FundHoldings withEarlierPrices(Fund fund, LocalDate newest) {
        NavPoint latest = fund.latest().orElseThrow();
        NavigableMap<LocalDate, BigDecimal> prices = new TreeMap<>();
        prices.put(latest.date(), latest.nav());
        navs.series(fund.schemeCode(), newest.minusDays(2L * maxDays), latest.date())
                .forEach(point -> prices.put(point.date(), point.nav()));
        return new FundHoldings(fund.trades(), latest.nav(), latest.date(), prices);
    }

    // Without a price the fund counts only towards the amounts paid and received, which need none.
    private static FundHoldings holdings(Fund fund) {
        NavPoint price = fund.latest()
                .orElseGet(() -> new NavPoint(firstDate(fund.trades()), BigDecimal.ZERO));
        return new FundHoldings(fund.trades(), price.nav(), price.date());
    }
}
