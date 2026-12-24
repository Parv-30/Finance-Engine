package com.financeengine.ai.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/** Whether another call may be made now: the daily and minute limits, the pause after
 * failures and the wait the service asked for. */
record Limits(int requestsPerMinute, int maxCallsPerDay) {

    static final int FAILURES_BEFORE_PAUSE = 5;
    static final Duration PAUSE = Duration.ofMinutes(15);
    static final Duration MINUTE = Duration.ofMinutes(1);

    static Instant dayStart(Instant now) {
        return now.atZone(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS).toInstant();
    }

    /** How long to wait; empty when a call may be made. */
    Optional<Duration> refusal(CallStore.Usage usage, Instant now) {
        Optional<Instant> paused = pausedUntil(usage, now);
        if (paused.isPresent()) {
            return Optional.of(Duration.between(now, paused.get()));
        }
        if (usage.callsToday() >= maxCallsPerDay) {
            return Optional.of(Duration.between(now, dayStart(now).plus(1, ChronoUnit.DAYS)));
        }
        if (usage.retryAt() != null && now.isBefore(usage.retryAt())) {
            return Optional.of(Duration.between(now, usage.retryAt()));
        }
        List<Instant> recent = usage.lastMinute();
        if (recent.size() >= requestsPerMinute) {
            Instant freesAt = recent.get(recent.size() - requestsPerMinute).plus(MINUTE);
            return Optional.of(Duration.between(now, freesAt));
        }
        return Optional.empty();
    }

    Optional<Instant> pausedUntil(CallStore.Usage usage, Instant now) {
        List<CallStore.Finished> latest = usage.latest();
        boolean allFailed = latest.size() >= FAILURES_BEFORE_PAUSE
                && latest.stream().noneMatch(call -> call.outcome() == CallStore.Outcome.OK);
        return allFailed
                ? Optional.of(latest.getFirst().at().plus(PAUSE)).filter(now::isBefore)
                : Optional.empty();
    }
}
