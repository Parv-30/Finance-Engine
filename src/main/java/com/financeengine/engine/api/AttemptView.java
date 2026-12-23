package com.financeengine.engine.api;

import java.time.Instant;

/** @param finishedAt null, like the outcome and error, while the attempt is running */
public record AttemptView(int attempt, String workerId, Instant startedAt, Instant finishedAt,
        String outcome, String error) {
}
