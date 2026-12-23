package com.financeengine.filings.internal.pdf;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** Cooperative: it is looked at between drawing instructions, not inside one. */
final class Deadline {

    private final Clock clock;
    private final Instant end;

    Deadline(Clock clock, Duration allowed) {
        this.clock = clock;
        this.end = clock.instant().plus(allowed);
    }

    void check() {
        if (clock.instant().isAfter(end)) {
            throw new PdfRefusedException(PdfRefusedException.Reason.TIMED_OUT);
        }
    }
}
