package com.financeengine.engine.api;

import java.time.Duration;

/** What examining a failed step led to. A signature names the fault found. */
public sealed interface RepairOutcome {

    /** Run the failed step again later, changing nothing. */
    record RetryLater(Duration after) implements RepairOutcome {
    }

    /**
     * A patch for the owner to decide on.
     *
     * @param patchJson data for {@link StepRepair#apply}, never code
     * @param evidenceJson what the owner is shown
     */
    record Proposed(String signature, String patchJson, ProposedBy proposedBy, String evidenceJson)
            implements RepairOutcome {
    }

    record NotRepairable(String signature, String reason) implements RepairOutcome {
    }
}
