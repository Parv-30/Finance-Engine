package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.StepContext;
import java.util.UUID;

/**
 * A step leased to one worker.
 *
 * @param attempt counting this one
 * @param leaseToken proves that the lease is still this claim's
 */
public record ClaimedStep(
        UUID stepRunId,
        UUID runId,
        String workflowName,
        int workflowVersion,
        String stepName,
        int seq,
        int attempt,
        String input,
        String traceId,
        UUID leaseToken) {

    public StepContext context() {
        return new StepContext(runId, stepName, attempt, runId + ":" + stepName, input);
    }
}
