package com.financeengine.marketdata.internal.nav.job;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryCompletenessTest {

    private static final LocalDate FILES_FROM = LocalDate.parse("2025-01-01");
    private static final LocalDate KNOWN_FROM = LocalDate.parse("2025-03-03");

    @Test
    void unbrokenPricesAreCompleteFromTheStartOfTheFiles() {
        assertThat(completeFrom(weekdays("2025-01-01", "2025-03-07"))).isEqualTo(FILES_FROM);
    }

    @Test
    void aBreakStopsTheMarkAtTheFirstPriceAfterIt() {
        List<LocalDate> dates = weekdays("2025-01-01", "2025-03-07").stream()
                .filter(day -> day.isBefore(LocalDate.parse("2025-02-03"))
                        || day.isAfter(LocalDate.parse("2025-02-11")))
                .toList();

        assertThat(completeFrom(dates)).isEqualTo("2025-02-12");
    }

    @Test
    void sevenDaysBetweenPricesAreAHolidayButEightAreABreak() {
        assertThat(completeFrom(dates("2025-01-01", "2025-01-08", "2025-01-15", "2025-01-22", "2025-01-29",
                "2025-02-05", "2025-02-12", "2025-02-19", "2025-02-26", "2025-03-05"))).isEqualTo(FILES_FROM);
        assertThat(completeFrom(dates("2025-02-17", "2025-02-25", "2025-03-03"))).isEqualTo("2025-02-25");
    }

    @Test
    void nothingBeforeTheFirstPriceIsClaimed() {
        assertThat(completeFrom(weekdays("2025-02-03", "2025-03-07"))).isEqualTo("2025-02-03");
    }

    @Test
    void aBreakThatReachesWhatIsAlreadyKnownExtendsNothing() {
        assertThat(completeFrom(weekdays("2025-01-01", "2025-02-14"))).isEqualTo(KNOWN_FROM);
        assertThat(completeFrom(List.of())).isEqualTo(KNOWN_FROM);
    }

    @Test
    void pricesFarAfterWhatIsKnownDoNotBridgeABreak() {
        assertThat(completeFrom(dates("2025-02-17", "2025-03-11"))).isEqualTo(KNOWN_FROM);
    }

    @Test
    void aBreakThatStraddlesTheMarkDoesNotMoveIt() {
        List<LocalDate> dates = new ArrayList<>(weekdays("2025-01-01", "2025-02-28"));
        dates.addAll(weekdays("2025-03-20", "2025-03-31"));

        assertThat(completeFrom(dates)).isEqualTo(KNOWN_FROM);
    }

    @Test
    void theMarkIsNeverMovedForward() {
        assertThat(HistoryCompleteness.completeFrom(weekdays("2025-01-01", "2025-03-07"),
                LocalDate.parse("2025-03-05"), KNOWN_FROM)).isEqualTo(KNOWN_FROM);
    }

    private static LocalDate completeFrom(List<LocalDate> dates) {
        return HistoryCompleteness.completeFrom(dates, FILES_FROM, KNOWN_FROM);
    }

    private static List<LocalDate> dates(String... texts) {
        return List.of(texts).stream().map(LocalDate::parse).toList();
    }

    private static List<LocalDate> weekdays(String from, String through) {
        return LocalDate.parse(from).datesUntil(LocalDate.parse(through).plusDays(1))
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY)
                .toList();
    }
}
