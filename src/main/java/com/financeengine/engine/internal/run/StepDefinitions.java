package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.util.List;
import java.util.Optional;

/** The definition behind a claimed step, in the version its run started with. */
final class StepDefinitions {

    private StepDefinitions() {
    }

    static Optional<StepDefinition> find(WorkflowRegistry registry, ClaimedStep step) {
        return steps(registry, step).stream()
                .filter(definition -> definition.name().equals(step.stepName()))
                .findFirst();
    }

    static StepDefinition require(WorkflowRegistry registry, ClaimedStep step) {
        return find(registry, step).orElseThrow(() -> new PermanentStepException(notRegistered(step)));
    }

    static String notRegistered(ClaimedStep step) {
        return "Workflow " + step.workflowName() + " version " + step.workflowVersion()
                + " with step " + step.stepName() + " is not registered";
    }

    static Optional<StepDefinition> after(WorkflowRegistry registry, ClaimedStep step) {
        StepDefinition current = require(registry, step);
        List<StepDefinition> steps = steps(registry, step);
        return steps.stream().skip(steps.indexOf(current) + 1L).findFirst();
    }

    private static List<StepDefinition> steps(WorkflowRegistry registry, ClaimedStep step) {
        return registry.find(step.workflowName(), step.workflowVersion())
                .map(WorkflowDefinition::steps)
                .orElse(List.of());
    }
}
