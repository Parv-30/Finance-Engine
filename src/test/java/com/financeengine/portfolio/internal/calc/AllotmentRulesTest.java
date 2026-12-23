package com.financeengine.portfolio.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class AllotmentRulesTest {

    private static final LocalDate FROM = LocalDate.of(2020, 7, 1);

    private final AllotmentRules rules = new AllotmentRules(new BigDecimal("0.005"), FROM, 3);

    @Test
    void takesStampDutyBeforeWorkingOutUnits() {
        // 10,000 x 0.005% = 0.50; 9,999.50 / 125 = 79.996
        assertThat(rules.stampDuty(number("10000"), FROM)).isEqualTo(number("0.50"));
        assertThat(rules.units(number("10000"), FROM, number("125"))).isEqualTo(number("79.996"));
    }

    @Test
    void chargesNoStampDutyBeforeItsStartDate() {
        LocalDate dayBefore = FROM.minusDays(1);

        assertThat(rules.stampDuty(number("10000"), dayBefore)).isEqualTo(number("0.00"));
        assertThat(rules.units(number("10000"), dayBefore, number("125"))).isEqualTo(number("80.000"));
    }

    @Test
    void roundsStampDutyHalfUp() {
        // 100,100 x 0.005% = 5.005 -> 5.01; (100,100 - 5.01) / 10 = 10,009.499
        assertThat(rules.stampDuty(number("100100"), FROM)).isEqualTo(number("5.01"));
        assertThat(rules.units(number("100100"), FROM, number("10"))).isEqualTo(number("10009.499"));
    }

    @Test
    void roundsUnitsHalfUp() {
        // 1,000.04 / 80 = 12.5005 -> 12.501
        assertThat(rules.units(number("1000.04"), FROM.minusDays(1), number("80")))
                .isEqualTo(number("12.501"));
    }

    private static BigDecimal number(String value) {
        return new BigDecimal(value);
    }
}
