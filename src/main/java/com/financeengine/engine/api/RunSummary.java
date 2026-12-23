package com.financeengine.engine.api;

import java.time.Instant;
import java.util.UUID;

/** @param finishedAt null while the run is running */
public record RunSummary(UUID id, String workflowName, int workflowVersion, String runKey,
        RunStatus status, String traceId, Instant createdAt, Instant finishedAt) {
}
