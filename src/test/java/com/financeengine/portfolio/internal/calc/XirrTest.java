package com.financeengine.portfolio.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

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

    private static List<CashFlow> yearly(String... amounts) {
        List<CashFlow> flows = new ArrayList<>();
        for (int year = 0; year < amounts.length; year++) {
            flows.add(new CashFlow(FIRST.plusDays(365L * year), new BigDecimal(amounts[year])));
        }
        return flows;
    }
}
