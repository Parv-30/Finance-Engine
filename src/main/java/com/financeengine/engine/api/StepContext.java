package com.financeengine.engine.api;

import java.util.UUID;

/** @param idempotencyKey {@code runId:stepName}, the same across attempts */
public record StepContext(UUID runId, String stepName, int attempt, String idempotencyKey, String inputJson) {
}
