package com.financeengine.engine.api;

import java.time.Instant;
import java.util.UUID;

/** A step that has given up, as it is handed to its {@link StepRepair}. */
public record FailedStep(UUID runId, String workflow, int version, String step, String inputJson,
        String exceptionType, Instant failedAt) {
}
