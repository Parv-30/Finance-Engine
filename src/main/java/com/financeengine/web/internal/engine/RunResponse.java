package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.RunSummary;
import java.time.Instant;
import java.util.UUID;

/** @param finishedAt null while the run is running */
record RunResponse(UUID id, String workflowName, int workflowVersion, String runKey, String status,
        String traceId, Instant createdAt, Instant finishedAt) {

    static RunResponse of(RunSummary run) {
        return new RunResponse(run.id(), run.workflowName(), run.workflowVersion(), run.runKey(),
                run.status().name(), run.traceId(), run.createdAt(), run.finishedAt());
    }
}
