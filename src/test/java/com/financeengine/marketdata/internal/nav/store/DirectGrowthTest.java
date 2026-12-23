package com.financeengine.marketdata.internal.nav.store;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which funds are Direct Growth (RFC 0004, "Which funds"). */
class DirectGrowthTest {

    private static final String EQUITY = "Open Ended Schemes(Equity Scheme - Large Cap Fund)";

    @ParameterizedTest
    @CsvSource({
            "Direct Plan, Growth",
            "DIRECT PLAN, GROWTH OPTION",
            "Direct, Cumulative",
            "Direct Plan, (Growth)",
    })
    void aDirectPlanWithAGrowthOptionIsOne(String plan, String option) {
        assertThat(DirectGrowth.matches(EQUITY, plan, option)).isTrue();
    }

    @ParameterizedTest
    @CsvSource({
            "Regular Plan, Growth",
            "Direct Plan, IDCW",
            "Direct Plan, IDCW Growth",
            "Direct Plan, Dividend Growth",
            "Direct Plan, Unclaimed Redemption Growth",
            "Direct Plan, Bonus",
    })
    void otherPlansAndOptionsAreNot(String plan, String option) {
        assertThat(DirectGrowth.matches(EQUITY, plan, option)).isFalse();
    }

    @Test
    void aBlankPlanOrOptionIsNot() {
        assertThat(DirectGrowth.matches(EQUITY, null, "Growth")).isFalse();
        assertThat(DirectGrowth.matches(EQUITY, "Direct Plan", null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Close Ended Schemes(Equity Scheme - ELSS)",
            "Interval Fund Schemes(Debt Scheme - Liquid Fund)",
            "Open Ended Schemes(Exchange Traded Funds (ETFs) - Gold ETF)",
            "Open Ended Schemes(Exchange Traded Funds (ETFs) - Equity ETF)",
            "Open Ended Schemes(Other Scheme - Gold ETF)",
            "open ended schemes(other scheme - other etfs)",
    })
    void closedIntervalAndEtfHeadingsAreNot(String heading) {
        assertThat(DirectGrowth.matches(heading, "Direct Plan", "Growth")).isFalse();
    }

    @Test
    void withoutAHeadingNothingIs() {
        assertThat(DirectGrowth.matches(null, "Direct Plan", "Growth")).isFalse();
    }

    @Test
    void otherOpenEndedHeadingsAre() {
        assertThat(DirectGrowth.matches("Open Ended Schemes(Other Scheme - Index Funds)", "Direct Plan", "Growth"))
                .isTrue();
        assertThat(DirectGrowth.matches("Open Ended Schemes(Growth)", "Direct Plan", "Growth")).isTrue();
    }
}
