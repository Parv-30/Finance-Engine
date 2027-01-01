package com.financeengine.portfolio.internal.calc;

import com.financeengine.portfolio.api.NoReturnReason;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The figures for one fund or for several together; {@code xirr} is null when there is none, and
 * {@code noReturn} then says why.
 */
public record Performance(
        BigDecimal invested, BigDecimal withdrawn, BigDecimal value, BigDecimal gain, Xirr xirr,
        NoReturnReason noReturn) {

    /** Each fund is valued on its own NAV date. */
    public static Performance of(List<FundHoldings> funds) {
        return withReturn(funds, cashFlows(funds));
    }

    /**
     * As {@link #of}, except that the return values every held fund on one date: the latest on which
     * each has a price at most {@code maxDays} old. There is none if that date is more than
     * {@code maxDays} behind the newest price, or if money moved after it. The other figures still
     * use each fund's latest price.
     */
    public static Performance combined(List<FundHoldings> funds, int maxDays) {
        List<FundHoldings> held = funds.stream().filter(fund -> fund.unitsHeld().signum() != 0).toList();
        // one held fund has one date as it is
        if (held.size() < 2) {
            return of(funds);
        }
        Optional<LocalDate> common = commonDate(held, maxDays);
        if (common.isEmpty()) {
            return withoutReturn(funds, NoReturnReason.NO_COMMON_DATE);
        }
        LocalDate date = common.get();
        if (funds.stream().flatMap(fund -> fund.trades().stream())
                .anyMatch(trade -> trade.cashFlowDate().isAfter(date))) {
            return withoutReturn(funds, NoReturnReason.TRADE_AFTER_COMMON_DATE);
        }
        List<CashFlow> flows = tradeFlows(funds);
        held.forEach(fund -> flows.add(new CashFlow(date, fund.valueAt(fund.navOn(date, maxDays)))));
        return withReturn(funds, flows);
    }

    private static Optional<LocalDate> commonDate(List<FundHoldings> held, int maxDays) {
        LocalDate newest = held.stream().map(FundHoldings::navDate).max(LocalDate::compareTo).orElseThrow();
        LocalDate date = held.stream().map(FundHoldings::navDate).min(LocalDate::compareTo).orElseThrow();
        for (; !date.isBefore(newest.minusDays(maxDays)); date = date.minusDays(1)) {
            LocalDate day = date;
            if (held.stream().allMatch(fund -> fund.navOn(day, maxDays) != null)) {
                return Optional.of(day);
            }
        }
        return Optional.empty();
    }

    private static Performance withReturn(List<FundHoldings> funds, List<CashFlow> flows) {
        Xirr xirr = Xirr.of(flows);
        return figures(funds, xirr, xirr == null ? Xirr.whyNone(flows) : null);
    }

    private static Performance withoutReturn(List<FundHoldings> funds, NoReturnReason why) {
        return figures(funds, null, why);
    }

    private static Performance figures(List<FundHoldings> funds, Xirr xirr, NoReturnReason noReturn) {
        BigDecimal invested = total(funds, Trade.Kind.BUY);
        BigDecimal withdrawn = total(funds, Trade.Kind.SELL);
        BigDecimal value = Money.rounded(
                funds.stream().map(FundHoldings::value).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal gain = value.add(withdrawn).subtract(invested);
        return new Performance(invested, withdrawn, value, gain, xirr, noReturn);
    }

    private static BigDecimal total(List<FundHoldings> funds, Trade.Kind kind) {
        return Money.rounded(funds.stream()
                .flatMap(fund -> fund.trades().stream())
                .filter(trade -> trade.kind() == kind)
                .map(Trade::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static List<CashFlow> cashFlows(List<FundHoldings> funds) {
        List<CashFlow> flows = tradeFlows(funds);
        funds.forEach(fund -> flows.add(new CashFlow(fund.valueDate(), fund.value())));
        return flows;
    }

    private static List<CashFlow> tradeFlows(List<FundHoldings> funds) {
        List<CashFlow> flows = new ArrayList<>();
        for (FundHoldings fund : funds) {
            for (Trade trade : fund.trades()) {
                BigDecimal amount = trade.kind() == Trade.Kind.BUY ? trade.amount().negate() : trade.amount();
                flows.add(new CashFlow(trade.cashFlowDate(), amount));
            }
        }
        return flows;
    }
}
