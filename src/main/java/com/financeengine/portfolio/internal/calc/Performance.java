package com.financeengine.portfolio.internal.calc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** The figures for one fund or for several together; {@code xirr} is null when there is none. */
public record Performance(
        BigDecimal invested, BigDecimal withdrawn, BigDecimal value, BigDecimal gain, Xirr xirr) {

    public static Performance of(List<FundHoldings> funds) {
        BigDecimal invested = total(funds, Trade.Kind.BUY);
        BigDecimal withdrawn = total(funds, Trade.Kind.SELL);
        BigDecimal value = Money.rounded(
                funds.stream().map(FundHoldings::value).reduce(BigDecimal.ZERO, BigDecimal::add));
        BigDecimal gain = value.add(withdrawn).subtract(invested);
        return new Performance(invested, withdrawn, value, gain, Xirr.of(cashFlows(funds)));
    }

    private static BigDecimal total(List<FundHoldings> funds, Trade.Kind kind) {
        return Money.rounded(funds.stream()
                .flatMap(fund -> fund.trades().stream())
                .filter(trade -> trade.kind() == kind)
                .map(Trade::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private static List<CashFlow> cashFlows(List<FundHoldings> funds) {
        List<CashFlow> flows = new ArrayList<>();
        for (FundHoldings fund : funds) {
            for (Trade trade : fund.trades()) {
                BigDecimal amount = trade.kind() == Trade.Kind.BUY ? trade.amount().negate() : trade.amount();
                flows.add(new CashFlow(trade.cashFlowDate(), amount));
            }
            flows.add(new CashFlow(fund.valueDate(), fund.value()));
        }
        return flows;
    }
}
