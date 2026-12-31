package com.financeengine.engine.internal.repair;

import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.StepRepair;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** A module's repair, made up: answers what the test says and keeps what it was given. */
class FakeStepRepair implements StepRepair {

    private final String workflow;

    final List<FailedStep> examined = new ArrayList<>();
    final List<String> applied = new ArrayList<>();
    Function<FailedStep, RepairOutcome> outcome =
            step -> new RepairOutcome.NotRepairable("unknown", "Nothing to try");
    Runnable write = () -> { };

    FakeStepRepair(String workflow) {
        this.workflow = workflow;
    }

    @Override
    public String workflow() {
        return workflow;
    }

    @Override
    public RepairOutcome examine(FailedStep step) {
        examined.add(step);
        return outcome.apply(step);
    }

    @Override
    public Runnable apply(UUID repairId, String patchJson) {
        return () -> {
            applied.add(repairId + " " + patchJson);
            write.run();
        };
    }
}
