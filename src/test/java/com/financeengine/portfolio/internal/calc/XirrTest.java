package com.financeengine.portfolio.internal.calc;

import static com.financeengine.portfolio.api.NoReturnReason.NOTHING_COUNTED;
import static com.financeengine.portfolio.api.NoReturnReason.NO_ANSWER;
import static com.financeengine.portfolio.api.NoReturnReason.ONE_WAY;
import static com.financeengine.portfolio.api.NoReturnReason.SAME_DAY;
import static com.financeengine.portfolio.api.NoReturnReason.SEVERAL_ANSWERS;
import static com.financeengine.portfolio.api.NoReturnReason.TOO_HIGH;
import static com.financeengine.portfolio.api.NoReturnReason.TOO_LOW;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Histories with more than one sign change, where more than one rate can fit. */
class XirrTest {

    /** 2021, 2022 and 2023 have 365 days, so these rates are exact. */
    private static final LocalDate FIRST = LocalDate.of(2021, 1, 1);

    @Test
    void givesNoRateWhenThreeFit() {
        // 10%, 20% and 30%
        assertThat(Xirr.of(yearly("-1000", "3600", "-4310", "1716"))).isNull();
    }

    @Test
    void givesNoRateWhenTwoOfThreeAreVeryClose() {
        // 10%, 10.01% and 30%
        assertThat(Xirr.of(yearly("-1000", "3500.1", "-4070.24", "1573.143"))).isNull();
    }

    @Test
    void givesNoRateWhenOneOfTwoOnlyTouchesZero() {
        // 10% twice over, and 30%
        assertThat(Xirr.of(yearly("-1000", "3500", "-4070", "1573"))).isNull();
    }

    @Test
    void givesNoRateWhenTwoFitAndBothEndsAgree() {
        // 10% and 20%
        assertThat(Xirr.of(yearly("-1000", "2300", "-1320"))).isNull();
    }

    @Test
    void keepsTheOnlyRateOfFlowsThatChangeSignOften() {
        assertThat(Xirr.of(yearly("-1000", "2100", "-2100", "1100")).percent())
                .isEqualByComparingTo("10.00");
    }

    @Test
    void keepsARateThatFitsThreeTimesOver() {
        assertThat(Xirr.of(yearly("-1000", "3300", "-3630", "1331")).percent())
                .isEqualByComparingTo("10.00");
    }

    @Test
    void countsSameDayFlowsTogether() {
        List<CashFlow> flows = new ArrayList<>(yearly("-1000", "1100"));
        flows.add(new CashFlow(FIRST, new BigDecimal("500")));
        flows.add(new CashFlow(FIRST, new BigDecimal("-500")));

        assertThat(Xirr.of(flows).percent()).isEqualByComparingTo("10.00");
    }

    @Test
    void saysThatMoreThanOneRateFits() {
        assertThat(Xirr.whyNone(yearly("-1000", "3600", "-4310", "1716"))).isEqualTo(SEVERAL_ANSWERS);
        // both ends of the range give the same sign
        assertThat(Xirr.whyNone(yearly("-1000", "2300", "-1320"))).isEqualTo(SEVERAL_ANSWERS);
        // one of the two only touches zero
        assertThat(Xirr.whyNone(yearly("-1000", "3500", "-4070", "1573"))).isEqualTo(SEVERAL_ANSWERS);
    }

    @Test
    void saysWhetherTheRateIsTooHighOrTooLowToShow() {
        assertThat(Xirr.whyNone(nextDay("-100", "10000"))).isEqualTo(TOO_HIGH);
        assertThat(Xirr.whyNone(nextDay("-100", "1"))).isEqualTo(TOO_LOW);
        // money taken out first and paid in later
        assertThat(Xirr.whyNone(nextDay("100", "-10000"))).isEqualTo(TOO_HIGH);
        // a tenth lost overnight is already close to everything when spread over a year
        assertThat(Xirr.whyNone(nextDay("-100", "90"))).isEqualTo(TOO_LOW);
    }

    @Test
    void saysThatNoRateFitsWhenTheSumNeverReachesZero() {
        assertThat(Xirr.whyNone(yearly("-1000", "1500", "-1000"))).isEqualTo(NO_ANSWER);
    }

    // a separate thread, because a search that never ends cannot be interrupted
    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void answersAtOnceWhenEveryDateNetsToNothing() {
        List<CashFlow> flows = new ArrayList<>(yearly("-100", "-100"));
        flows.addAll(yearly("100", "100"));

        assertThat(Xirr.of(flows)).isNull();
        assertThat(Xirr.whyNone(flows)).isEqualTo(SEVERAL_ANSWERS);
    }

    private static List<CashFlow> nextDay(String first, String second) {
        return List.of(new CashFlow(FIRST, new BigDecimal(first)),
                new CashFlow(FIRST.plusDays(1), new BigDecimal(second)));
    }

    @Test
    void saysThatNothingWasCountedOrThatMoneyMovedOneWayOrOnOneDay() {
        assertThat(Xirr.whyNone(List.of())).isEqualTo(NOTHING_COUNTED);
        assertThat(Xirr.whyNone(yearly("-1000", "0"))).isEqualTo(ONE_WAY);
        assertThat(Xirr.whyNone(List.of(new CashFlow(FIRST, new BigDecimal("-100")),
                new CashFlow(FIRST, new BigDecimal("101"))))).isEqualTo(SAME_DAY);
    }

    private static List<CashFlow> yearly(String... amounts) {
        List<CashFlow> flows = new ArrayList<>();
        for (int year = 0; year < amounts.length; year++) {
            flows.add(new CashFlow(FIRST.plusDays(365L * year), new BigDecimal(amounts[year])));
        }
        return flows;
    }
}
