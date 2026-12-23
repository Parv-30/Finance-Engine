package com.financeengine.engine.api;

import java.time.Instant;
import java.util.List;

/**
 * @param lastError null if no attempt has failed or been deferred
 * @param outputJson null until the step succeeds
 */
public record StepView(String name, int seq, StepStatus status, int attempt, Instant availableAt,
        String lastError, String outputJson, List<AttemptView> attempts) {
}
