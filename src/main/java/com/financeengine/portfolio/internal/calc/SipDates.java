package com.financeengine.portfolio.internal.calc;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/** The dates on which a monthly SIP has fallen due. */
public final class SipDates {

    private SipDates() {
    }

    /** From the start date to the earlier of the end date (may be null) and today, both included. */
    public static List<LocalDate> due(int dayOfMonth, LocalDate start, LocalDate end, LocalDate today) {
        LocalDate last = end != null && end.isBefore(today) ? end : today;
        List<LocalDate> dates = new ArrayList<>();
        for (YearMonth month = YearMonth.from(start);
                !month.isAfter(YearMonth.from(last));
                month = month.plusMonths(1)) {
            LocalDate date = month.atDay(Math.min(dayOfMonth, month.lengthOfMonth()));
            if (!date.isBefore(start) && !date.isAfter(last)) {
                dates.add(date);
            }
        }
        return dates;
    }
}
