package com.financeengine.ai.internal;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** The record of calls. Limits, pause and reuse are all worked out from it, so they survive restarts. */
interface CallStore {

    enum Outcome { OK, FAILED, REJECTED, RATE_LIMITED }

    record NewCall(UUID id, String requestHash, String purpose, String model, String promptVersion, Instant at) {
    }

    /**
     * @param reply only for {@link Outcome#OK}
     * @param retryAt until when the service asked for no more calls; null when it did not
     * @param discardedAt set for a reply that is not kept, and so is never given again
     */
    record CallResult(Outcome outcome, Integer httpStatus, Integer inputTokens, Integer outputTokens,
            String reply, Instant finishedAt, Instant retryAt, Instant discardedAt) {

        CallResult(Outcome outcome, Integer httpStatus, Integer inputTokens, Integer outputTokens,
                String reply, Instant finishedAt, Instant retryAt) {
            this(outcome, httpStatus, inputTokens, outputTokens, reply, finishedAt, retryAt, null);
        }
    }

    record Finished(Outcome outcome, Instant at) {
    }

    /**
     * @param callsToday calls since midnight UTC
     * @param lastMinute when the calls of the last 60 seconds were made, oldest first
     * @param latest the newest finished calls, newest first, without those told to slow down; each
     *        with the time it ended
     * @param retryAt the latest time the service asked to wait until, if still ahead; else null
     */
    record Usage(int callsToday, List<Instant> lastMinute, List<Finished> latest, Instant retryAt) {
    }

    /** The newest successful reply that was not discarded. */
    Optional<String> reply(String requestHash);

    /** Ends the reuse of every reply so far to this request; the calls still count. */
    void discard(String requestHash, Instant at);

    /**
     * Records the call as pending, unless the rule refuses it for the returned time. No other call
     * can be admitted between the reading of the usage and the recording.
     */
    Optional<Duration> admit(NewCall call, Function<Usage, Optional<Duration>> refusal);

    void finish(UUID id, CallResult result);

    Usage usage(Instant now);
}
