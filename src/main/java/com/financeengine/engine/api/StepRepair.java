package com.financeengine.engine.api;

import java.util.UUID;

/**
 * How a module repairs a dead step of one of its workflows, published as a Spring bean, as with
 * {@link WorkflowDefinition} and {@link EventHandler}. The workflow must be
 * {@code aiRepairAllowed}.
 */
public interface StepRepair {

    String workflow();

    /**
     * Changes nothing that it proposes: only {@link #apply} does. It may keep its own record of what it has
     * tried, such as the model calls made, and that record stays whatever becomes of the examination.
     * May throw {@link StepDeferredException}.
     */
    RepairOutcome examine(FailedStep step);

    /**
     * Writes for an approved patch; run in the approval transaction.
     *
     * @return the writing, to be run by the caller
     */
    Runnable apply(UUID repairId, String patchJson);
}
