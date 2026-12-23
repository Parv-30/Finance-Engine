package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.AttemptView;
import java.time.Instant;

/** @param finishedAt null, like the outcome and error, while the attempt is running */
record AttemptResponse(int attempt, String workerId, Instant startedAt, Instant finishedAt, String outcome,
        String error) {

    static AttemptResponse of(AttemptView attempt) {
        return new AttemptResponse(attempt.attempt(), attempt.workerId(), attempt.startedAt(),
                attempt.finishedAt(), attempt.outcome(), attempt.error());
    }
}
