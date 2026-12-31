package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.RetryPolicy;
import java.time.Duration;

/** How long a step waits before it is due again. */
public final class Delays {

    private static final Duration LONGEST = Duration.ofDays(365);
    private static final Duration UNSPECIFIED_DEFERRAL = Duration.ofMinutes(1);

    private Delays() {
    }

    static Duration backoff(RetryPolicy retry, int attempt) {
        long maximum = bounded(retry.maxBackoff()).toMillis();
        double grown = bounded(retry.initialBackoff()).toMillis() * Math.pow(retry.multiplier(), attempt - 1.0);
        // Not Math.min: an overflow to infinity or NaN must give the maximum.
        return Duration.ofMillis(grown < maximum ? (long) grown : maximum);
    }

    // A missing, zero or negative delay would have the step claimed again at once, without end.
    public static Duration deferral(Duration asked) {
        return asked == null || asked.compareTo(Duration.ZERO) <= 0 ? UNSPECIFIED_DEFERRAL : bounded(asked);
    }

    /** Keeps date arithmetic from overflowing. */
    private static Duration bounded(Duration duration) {
        if (duration.isNegative()) {
            return Duration.ZERO;
        }
        return duration.compareTo(LONGEST) > 0 ? LONGEST : duration;
    }
}
