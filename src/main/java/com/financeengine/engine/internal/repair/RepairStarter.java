package com.financeengine.engine.internal.repair;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.run.StepDied;
import org.springframework.stereotype.Component;

/** Starts one repair run for each dead step whose workflow has a repair. */
@Component
class RepairStarter implements EventHandler {

    private final RepairStore store;
    private final StepRepairs repairs;
    private final WorkflowLauncher launcher;

    RepairStarter(RepairStore store, StepRepairs repairs, WorkflowLauncher launcher) {
        this.store = store;
        this.repairs = repairs;
        this.launcher = launcher;
    }

    @Override
    public String consumerName() {
        return "engine.repair-starter";
    }

    @Override
    public String eventType() {
        return StepDied.TYPE;
    }

    @Override
    public int eventVersion() {
        return StepDied.VERSION;
    }

    @Override
    public void handle(Event event) {
        StepDied died = StepDied.parse(event.payloadJson());
        boolean repairable = store.workflowOf(died.runId()).flatMap(repairs::of).isPresent();
        if (repairable) {
            launcher.start(RepairWorkflow.NAME, event.id().toString(), event.payloadJson());
        }
    }
}
