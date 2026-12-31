package com.financeengine.marketdata.internal.nav.freshness;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/** Today is 2026-12-31 in India. */
class JdbcNavFreshnessTest {

    @SuppressWarnings("unchecked")
    private final Supplier<Optional<LocalDate>> newest = mock(Supplier.class);

    private final JdbcNavFreshness freshness = new JdbcNavFreshness(newest,
            Clock.fixed(Instant.parse("2026-12-30T20:00:00Z"), ZoneOffset.UTC), ZoneId.of("Asia/Kolkata"));

    @Test
    void theNewestDateIsGivenOnlyWhenItIsMoreThanTheDaysOld() {
        stored("2026-12-26");
        assertThat(freshness.newerThan(4)).contains(LocalDate.parse("2026-12-26"));

        stored("2026-12-27");
        assertThat(freshness.newerThan(4)).isEmpty();
    }

    @Test
    void nothingStoredHasNoDate() {
        when(newest.get()).thenReturn(Optional.empty());

        assertThat(freshness.newerThan(4)).isEmpty();
    }

    private void stored(String date) {
        when(newest.get()).thenReturn(Optional.of(LocalDate.parse(date)));
    }
}
