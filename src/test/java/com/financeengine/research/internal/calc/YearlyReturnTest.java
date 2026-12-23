package com.financeengine.research.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class YearlyReturnTest {

    @Test
    void isTheRootOfTheGrowthLessOneInPercent() {
        assertPercent("100", "161.051", 5, "10");
        assertPercent("100", "3200", 5, "100");
        assertPercent("100", "51.2", 3, "-20");
        assertPercent("100", "100", 5, "0");
        assertPercent("100", "0.1", 3, "-90");
        // 2^(1/3) - 1
        assertPercent("50", "100", 3, "25.99210498948731647672106072782284");
    }

    private static void assertPercent(String start, String end, int years, String expected) {
        assertThat(YearlyReturn.percent(new BigDecimal(start), new BigDecimal(end), years))
                .isCloseTo(new BigDecimal(expected), within(new BigDecimal("1E-25")));
    }
}
