package com.financeengine.web.internal.repairs;

import com.fasterxml.jackson.annotation.JsonRawValue;
import com.financeengine.engine.api.Repair;
import java.time.Instant;
import java.util.UUID;

/**
 * @param proposedBy null if no patch was proposed
 * @param reason why the step could not be repaired
 * @param evidence sent as the JSON it already is, not as text; null if there is none
 * @param decidedAt null until decided
 */
record RepairResponse(UUID id, UUID runId, String workflowName, String stepName, String status,
        String proposedBy, String reason, @JsonRawValue String evidence, Instant createdAt,
        Instant decidedAt) {

    static RepairResponse of(Repair repair) {
        return new RepairResponse(repair.id(), repair.runId(), repair.workflow(), repair.step(),
                repair.status().name(), repair.proposedBy() == null ? null : repair.proposedBy().name(),
                repair.reason(), repair.evidenceJson(), repair.createdAt(), repair.decidedAt());
    }
}
