package com.financeengine.engine.api;

import java.time.Instant;
import java.util.UUID;

/**
 * @param proposedBy null if no patch was proposed
 * @param reason why the step could not be repaired
 * @param evidenceJson what the owner is shown about a proposed patch
 * @param decidedAt null until decided
 */
public record Repair(UUID id, UUID runId, String workflow, String step, RepairStatus status,
        ProposedBy proposedBy, String reason, String evidenceJson, Instant createdAt,
        Instant decidedAt) {
}
