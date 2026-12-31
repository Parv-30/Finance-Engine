package com.financeengine.engine.internal.run;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/** Times as the database keeps them. */
public final class Timestamps {

    private Timestamps() {
    }

    // timestamptz holds microseconds; anything finer would be rounded, possibly upwards.
    public static Instant now(Clock clock) {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    /** The driver does not take an {@link Instant}. */
    public static OffsetDateTime column(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
