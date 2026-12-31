package com.financeengine.engine.internal.repair;

import com.financeengine.engine.api.StepRepair;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Every registered repair. One for a workflow that does not allow repair stops startup. */
@Component
class StepRepairs {

    private final Map<String, StepRepair> byWorkflow = new HashMap<>();

    StepRepairs(List<StepRepair> published, WorkflowRegistry registry) {
        for (StepRepair repair : published) {
            String workflow = repair.workflow();
            if (!registry.latest(workflow).map(WorkflowDefinition::aiRepairAllowed).orElse(false)) {
                throw new IllegalStateException("Workflow " + workflow + " does not allow repair");
            }
            if (byWorkflow.put(workflow, repair) != null) {
                throw new IllegalStateException("Workflow " + workflow + " has two repairs");
            }
        }
    }

    Optional<StepRepair> of(String workflow) {
        return Optional.ofNullable(byWorkflow.get(workflow));
    }
}
