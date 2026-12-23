package com.financeengine.engine.api;

import java.util.List;
import java.util.Optional;

/**
 * A workflow a module publishes as a Spring bean.
 *
 * @param name such as {@code marketdata.nav-collection}
 * @param steps run in order
 * @param aiRepairAllowed false for anything holding private data
 */
public record WorkflowDefinition(
        String name,
        int version,
        List<StepDefinition> steps,
        Optional<Schedule> schedule,
        boolean aiRepairAllowed) {

    public WorkflowDefinition {
        // What was checked at startup must not change afterwards.
        steps = List.copyOf(steps);
    }
}
