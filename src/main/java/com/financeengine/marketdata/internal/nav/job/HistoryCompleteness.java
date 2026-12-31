package com.financeengine.marketdata.internal.nav.job;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * How far back one fund's stored prices run without a break. A file that was cut short or left the
 * fund out must not be taken for its history.
 */
final class HistoryCompleteness {

    // Weekends and holidays leave a few days without a price; more than this is taken to be missing.
    static final int LONGEST_GAP_DAYS = 7;

    private HistoryCompleteness() {
    }

    /**
     * The date from which the fund can be marked complete: {@code filesFrom} if its prices reach
     * back to there, the first price after the latest break if not, and {@code knownFrom}, which is
     * never moved forward, if the break is next to it or straddles it.
     *
     * @param dates the fund's price dates, oldest first
     * @param knownFrom from when the fund is already marked complete
     */
    static LocalDate completeFrom(List<LocalDate> dates, LocalDate filesFrom, LocalDate knownFrom) {
        if (!filesFrom.isBefore(knownFrom)) {
            return knownFrom;
        }
        Optional<LocalDate> next = dates.stream().filter(date -> !date.isBefore(knownFrom)).findFirst();
        Optional<LocalDate> previous = dates.reversed().stream()
                .filter(date -> date.isBefore(knownFrom) && !date.isBefore(filesFrom))
                .findFirst();
        if (next.isPresent() && previous.isPresent()
                && previous.get().isBefore(next.get().minusDays(LONGEST_GAP_DAYS))) {
            return knownFrom;
        }
        LocalDate reached = next.orElse(knownFrom);
        for (LocalDate date : dates.reversed()) {
            if (date.isBefore(reached)) {
                if (date.isBefore(filesFrom) || date.isBefore(reached.minusDays(LONGEST_GAP_DAYS))) {
                    break;
                }
                reached = date;
            }
        }
        if (!reached.minusDays(LONGEST_GAP_DAYS).isAfter(filesFrom)) {
            return filesFrom;
        }
        return reached.isBefore(knownFrom) ? reached : knownFrom;
    }
}
