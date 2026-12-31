package com.financeengine.engine.api;

import java.util.UUID;

/**
 * How a module repairs a dead step of one of its workflows, published as a Spring bean, as with
 * {@link WorkflowDefinition} and {@link EventHandler}. The workflow must be
 * {@code aiRepairAllowed}.
 */
public interface StepRepair {

    String workflow();

    /** Writes nothing. May throw {@link StepDeferredException}. */
    RepairOutcome examine(FailedStep step);

    /**
     * Writes for an approved patch; run in the approval transaction.
     *
     * @return the writing, to be run by the caller
     */
    Runnable apply(UUID repairId, String patchJson);
}
