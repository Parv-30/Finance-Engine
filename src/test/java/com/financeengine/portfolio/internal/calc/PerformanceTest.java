package com.financeengine.portfolio.internal.calc;

import static com.financeengine.portfolio.internal.calc.Trade.Kind.BUY;
import static com.financeengine.portfolio.internal.calc.Trade.Kind.SELL;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.portfolio.api.NoReturnReason;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class PerformanceTest {

    @Test
    void matchesTheHandWorkedExample() {
        // 10,000 x 1.08^2 + 10,000 x 1.08 = 11,664 + 10,800 = 22,464 = 180 units x 124.80
        FundHoldings fund = fund("2023-01-01", "124.8000",
                trade(BUY, "2021-01-01", "10000", "100.000"),
                trade(BUY, "2022-01-01", "10000", "80.000"));

        Performance result = Performance.of(List.of(fund));

        assertThat(fund.unitsHeld()).isEqualByComparingTo("180");
        assertThat(result.value()).isEqualTo(number("22464.00"));
        assertThat(result.invested()).isEqualTo(number("20000.00"));
        assertThat(result.withdrawn()).isEqualTo(number("0.00"));
        assertThat(result.gain()).isEqualTo(number("2464.00"));
        assertThat(result.xirr()).isEqualTo(new Xirr(number("8.00"), false));
    }

    @Test
    void countsSellsAsMoneyReceived() {
        // -10,000 x 1.1^2 + 6,000 x 1.1 + 50 units x 110 = -12,100 + 6,600 + 5,500 = 0
        FundHoldings fund = fund("2023-01-01", "110",
                trade(BUY, "2021-01-01", "10000", "100.000"),
                trade(SELL, "2022-01-01", "6000", "50.000"));

        Performance result = Performance.of(List.of(fund));

        assertThat(fund.unitsHeld()).isEqualByComparingTo("50");
        assertThat(result.invested()).isEqualTo(number("10000.00"));
        assertThat(result.withdrawn()).isEqualTo(number("6000.00"));
        assertThat(result.value()).isEqualTo(number("5500.00"));
        assertThat(result.gain()).isEqualTo(number("1500.00"));
        assertThat(result.xirr()).isEqualTo(new Xirr(number("10.00"), false));
    }

    @Test
    void reportsANegativeReturn() {
        Performance result = Performance.of(List.of(
                fund("2023-01-01", "90", trade(BUY, "2022-01-01", "10000", "100"))));

        assertThat(result.gain()).isEqualTo(number("-1000.00"));
        assertThat(result.xirr()).isEqualTo(new Xirr(number("-10.00"), false));
    }

    @Test
    void goesBackToAnEarlierDateWhenOneFundHasAGapInItsPrices() {
        // on 2023-01-02, the stale fund's last date, the other fund's price is 13 days old
        FundHoldings gap = priced(Map.of("2022-12-20", "105", "2023-01-08", "130"),
                trade(BUY, "2022-01-01", "10000", "100"));
        FundHoldings stale = priced(Map.of("2022-12-29", "110", "2023-01-02", "111"),
                trade(BUY, "2022-01-01", "10000", "100"));

        // 2022-12-30 is the latest date with a price for each at most 10 days old: 105 and 110
        Performance result = Performance.combined(List.of(gap, stale), 10);

        // 21,500 for 20,000 over 363 days: 1.075^(365/363) - 1
        assertThat(result.xirr()).isEqualTo(new Xirr(number("7.54"), true));
        assertThat(result.value()).isEqualTo(number("24100.00"));
    }

    @Test
    void valuesEachFundOnItsOwnNavDate() {
        // both at 8%: -20,000 + 10,800 / 1.08 + 11,664 / 1.08^2 = 0
        FundHoldings later = fund("2023-01-01", "116.64", trade(BUY, "2021-01-01", "10000", "100"));
        FundHoldings earlier = fund("2022-01-01", "108", trade(BUY, "2021-01-01", "10000", "100"));

        Performance result = Performance.of(List.of(later, earlier));

        assertThat(result.invested()).isEqualTo(number("20000.00"));
        assertThat(result.value()).isEqualTo(number("22464.00"));
        assertThat(result.gain()).isEqualTo(number("2464.00"));
        assertThat(result.xirr()).isEqualTo(new Xirr(number("8.00"), false));
    }

    @Test
    void roundsValueHalfUp() {
        // 1.250 x 100.0040 = 125.005 -> 125.01
        Performance result = Performance.of(List.of(
                fund("2023-01-01", "100.0040", trade(BUY, "2022-01-01", "125", "1.250"))));

        assertThat(result.value()).isEqualTo(number("125.01"));
    }

    @Test
    void marksAPeriodUnderAYearAsShort() {
        // 1.01^(365 / 10) - 1 = 43.79%
        Performance result = Performance.of(List.of(
                fund("2023-01-11", "101", trade(BUY, "2023-01-01", "10000", "100"))));

        assertThat(result.xirr()).isEqualTo(new Xirr(number("43.79"), true));
    }

    @Test
    void callsOnlyLessThan365DaysShort() {
        Trade buy = trade(BUY, "2022-01-01", "10000", "100");

        assertThat(Performance.of(List.of(fund("2022-12-31", "110", buy))).xirr().shortPeriod()).isTrue();
        assertThat(Performance.of(List.of(fund("2023-01-01", "110", buy))).xirr().shortPeriod()).isFalse();
    }

    @Test
    void worksOutAFundSoldCompletely() {
        // nothing left, so the sale on the second day is the last flow: 11,000 / 10,000 = 10%
        Performance result = Performance.of(List.of(fund("2024-06-01", "200",
                trade(BUY, "2022-01-01", "10000", "100"),
                trade(SELL, "2023-01-01", "11000", "100"))));

        assertThat(result.value()).isEqualTo(number("0.00"));
        assertThat(result.gain()).isEqualTo(number("1000.00"));
        assertThat(result.xirr()).isEqualTo(new Xirr(number("10.00"), false));
    }

    @Test
    void hasNoXirrWhenTheFlowsDoNotChangeSign() {
        assertThat(Performance.of(List.of()).xirr()).isNull();
        // worth nothing: only the buy remains
        assertThat(Performance.of(List.of(
                fund("2023-01-01", "0", trade(BUY, "2022-01-01", "10000", "100")))).xirr()).isNull();
    }

    @Test
    void hasNoXirrWhenEverythingFallsOnOneDay() {
        Trade buy = trade(BUY, "2023-01-01", "10000", "100");

        assertThat(Performance.of(List.of(fund("2023-01-01", "101", buy))).xirr()).isNull();
        assertThat(Performance.of(List.of(fund("2023-01-01", "100", buy))).xirr()).isNull();
    }

    @Test
    void hasNoXirrOutsideTheSearchedRange() {
        Trade buy = trade(BUY, "2023-01-01", "100", "1");

        assertThat(Performance.of(List.of(fund("2023-01-02", "10000", buy))).xirr()).isNull();
        assertThat(Performance.of(List.of(fund("2023-01-02", "1", buy))).xirr()).isNull();
    }

    @Test
    void hasNoXirrForALoneBuyDatedAfterTheNav() {
        // the value is dated with the buy, so both flows fall on one day
        Performance result = Performance.of(List.of(
                fund("2023-01-01", "100.5", trade(BUY, "2023-01-02", "10000", "100"))));

        assertThat(result.value()).isEqualTo(number("10050.00"));
        assertThat(result.xirr()).isNull();
    }

    @Test
    void datesTheValueNoEarlierThanTheLatestTrade() {
        // on 2023-01-01: -11,000 + 200 units x 110 = 11,000, 10% on the 10,000 of 365 days before
        Performance result = Performance.of(List.of(fund("2022-12-31", "110",
                trade(BUY, "2022-01-01", "10000", "100"),
                trade(BUY, "2023-01-01", "11000", "100"))));

        assertThat(result.value()).isEqualTo(number("22000.00"));
        assertThat(result.gain()).isEqualTo(number("1000.00"));
        assertThat(result.xirr()).isEqualTo(new Xirr(number("10.00"), false));
    }

    @Test
    void datesAPurchaseByTheNavItWasAllottedAt() {
        // XIRR worked out separately: 8.81% from the allotment dates, 8.50% from the due dates
        Performance result = Performance.of(List.of(fund("2026-12-23", "101",
                allotted(BUY, "2026-10-24", "2026-10-26"),
                allotted(BUY, "2026-11-24", "2026-11-25"))));

        assertThat(result.xirr()).isEqualTo(new Xirr(number("8.81"), true));
    }

    @Test
    void measuresTheShortPeriodFromTheAllotment() {
        // 365 days from the due date, 363 from the allotment
        Performance result = Performance.of(List.of(
                fund("2023-01-01", "110", allotted(BUY, "2022-01-01", "2022-01-03"))));

        assertThat(result.xirr().shortPeriod()).isTrue();
    }

    @Test
    void datesASellByItsTradeDate() {
        // as countsSellsAsMoneyReceived, whatever NAV date the sell carries
        Performance result = Performance.of(List.of(fund("2023-01-01", "110",
                trade(BUY, "2021-01-01", "10000", "100.000"),
                new Trade(SELL, LocalDate.parse("2022-01-01"), number("6000"), number("50.000"),
                        LocalDate.parse("2022-03-01")))));

        assertThat(result.xirr()).isEqualTo(new Xirr(number("10.00"), false));
    }

    @Test
    void saysWhyThereIsNoXirrAndNothingWhenThereIsOne() {
        Trade buy = trade(BUY, "2023-01-01", "10000", "100");

        assertThat(Performance.of(List.of()).noReturn()).isEqualTo(NoReturnReason.NOTHING_COUNTED);
        assertThat(Performance.of(List.of(fund("2023-01-01", "101", buy))).noReturn())
                .isEqualTo(NoReturnReason.SAME_DAY);
        assertThat(Performance.of(List.of(fund("2024-01-01", "101", buy))).noReturn()).isNull();
    }

    private static Trade allotted(Trade.Kind kind, String date, String navDate) {
        return new Trade(kind, LocalDate.parse(date), number("5000"), number("50"), LocalDate.parse(navDate));
    }

    private static FundHoldings fund(String navDate, String nav, Trade... trades) {
        return new FundHoldings(List.of(trades), number(nav), LocalDate.parse(navDate));
    }

    private static FundHoldings priced(Map<String, String> prices, Trade... trades) {
        NavigableMap<LocalDate, BigDecimal> byDate = new TreeMap<>();
        prices.forEach((date, nav) -> byDate.put(LocalDate.parse(date), number(nav)));
        return new FundHoldings(List.of(trades), byDate.lastEntry().getValue(), byDate.lastKey(), byDate);
    }

    private static Trade trade(Trade.Kind kind, String date, String amount, String units) {
        return new Trade(kind, LocalDate.parse(date), number(amount), number(units));
    }

    private static BigDecimal number(String value) {
        return new BigDecimal(value);
    }
}
