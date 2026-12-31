package com.financeengine.marketdata.internal.nav.freshness;

import com.financeengine.marketdata.api.NavFreshness;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import java.util.function.Supplier;

class JdbcNavFreshness implements NavFreshness {

    private final Supplier<Optional<LocalDate>> newest;
    private final Clock clock;
    private final ZoneId zone;

    JdbcNavFreshness(Supplier<Optional<LocalDate>> newest, Clock clock, ZoneId zone) {
        this.newest = newest;
        this.clock = clock;
        this.zone = zone;
    }

    @Override
    public Optional<LocalDate> newerThan(int days) {
        LocalDate oldestAllowed = LocalDate.ofInstant(clock.instant(), zone).minusDays(days);
        return newest.get().filter(date -> date.isBefore(oldestAllowed));
    }
}
