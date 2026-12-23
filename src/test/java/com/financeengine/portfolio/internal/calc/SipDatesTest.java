package com.financeengine.portfolio.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class SipDatesTest {

    @Test
    void usesTheLastDayOfAShorterMonth() {
        assertThat(SipDates.due(31, date("2023-01-15"), null, date("2023-05-30")))
                .containsExactly(date("2023-01-31"), date("2023-02-28"), date("2023-03-31"), date("2023-04-30"));
    }

    @Test
    void knowsLeapYears() {
        assertThat(SipDates.due(30, date("2024-02-01"), null, date("2024-03-01")))
                .containsExactly(date("2024-02-29"));
    }

    @Test
    void startsInTheNextMonthWhenTheDayHasPassed() {
        assertThat(SipDates.due(5, date("2023-01-10"), null, date("2023-02-05")))
                .containsExactly(date("2023-02-05"));
    }

    @Test
    void includesTheStartAndEndDates() {
        assertThat(SipDates.due(10, date("2022-12-10"), date("2023-01-10"), date("2023-06-01")))
                .containsExactly(date("2022-12-10"), date("2023-01-10"));
    }

    @Test
    void createsNothingBeforeTheFirstDueDate() {
        assertThat(SipDates.due(10, date("2023-03-01"), null, date("2023-02-20"))).isEmpty();
        assertThat(SipDates.due(31, date("2023-02-01"), null, date("2023-02-27"))).isEmpty();
    }

    private static LocalDate date(String value) {
        return LocalDate.parse(value);
    }
}
