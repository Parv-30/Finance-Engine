package com.financeengine.portfolio.internal.service;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.portfolio.api.InvalidPortfolioEntryException;
import com.financeengine.portfolio.internal.config.PortfolioProperties;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** What a value must be to be accepted. No message repeats the value. */
@Component
class Entries {

    private static final BigDecimal AMOUNT_LIMIT = new BigDecimal("1000000000");
    private static final BigDecimal UNIT_LIMIT = new BigDecimal("1000000000");
    private static final int AMOUNT_PLACES = 2;
    private static final int UNIT_PLACES = 4;
    private static final int LAST_DAY = 31;

    private final NavHistory navs;
    private final Today today;

    private final LocalDate earliestDate;

    Entries(NavHistory navs, Today today, PortfolioProperties properties) {
        this.navs = navs;
        this.today = today;
        this.earliestDate = properties.earliestDate();
    }

    void fundExists(int schemeCode) {
        require(navs.scheme(schemeCode).isPresent(), "There is no such fund");
    }

    void amount(BigDecimal amount) {
        require(amount != null && amount.signum() > 0 && amount.compareTo(AMOUNT_LIMIT) < 0
                        && hasAtMost(amount, AMOUNT_PLACES),
                "An amount must be positive, below 1,000,000,000 and have at most 2 decimal places");
    }

    void units(BigDecimal units) {
        require(units.signum() > 0 && units.compareTo(UNIT_LIMIT) < 0 && hasAtMost(units, UNIT_PLACES),
                "Units must be positive, below 1,000,000,000 and have at most 4 decimal places");
    }

    void tradeDate(LocalDate date) {
        require(date != null && !date.isAfter(today.date()), "A trade date must be given and not be in the future");
        notTooEarly(date, "The trade date is too early");
    }

    void dayOfMonth(int day) {
        require(day >= 1 && day <= LAST_DAY, "The day of the month must be from 1 to 31");
    }

    void sipDates(LocalDate start, LocalDate end) {
        require(start != null, "A start date is required");
        notTooEarly(start, "The start date is too early");
        require(end == null || !end.isBefore(start), "The end date must not be before the start date");
    }

    private void notTooEarly(LocalDate date, String reason) {
        require(!date.isBefore(earliestDate), reason);
    }

    static void require(boolean acceptable, String reason) {
        if (!acceptable) {
            throw new InvalidPortfolioEntryException(reason);
        }
    }

    private static boolean hasAtMost(BigDecimal value, int places) {
        return value.stripTrailingZeros().scale() <= places;
    }
}
