package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.StepView;
import java.time.Instant;
import java.util.List;

/** @param output the step's JSON, as text exactly as it was stored; null until the step succeeds */
record StepResponse(String name, int seq, String status, int attempt, Instant availableAt, String lastError,
        String output, List<AttemptResponse> attempts) {

    static StepResponse of(StepView step) {
        return new StepResponse(step.name(), step.seq(), step.status().name(), step.attempt(), step.availableAt(),
                step.lastError(), step.outputJson(), step.attempts().stream().map(AttemptResponse::of).toList());
    }
}
