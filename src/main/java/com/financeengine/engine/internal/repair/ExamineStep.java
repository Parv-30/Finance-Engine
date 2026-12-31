package com.financeengine.engine.internal.repair;

import com.financeengine.engine.api.FailedStep;
import com.financeengine.engine.api.RepairOutcome;
import com.financeengine.engine.api.RepairStatus;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.internal.run.Delays;
import com.financeengine.engine.internal.run.StepDied;
import com.financeengine.engine.internal.run.Timestamps;
import java.time.Clock;
import java.util.List;
import java.util.function.Supplier;

/**
 * Asks the module what to do about a dead step. Everything that follows is written by the step's
 * completion, so an examination that is killed or repeated leaves one result or none.
 */
class ExamineStep implements StepHandler {

    private static final String OUTPUT = "{}";

    private final RepairStore store;
    private final Supplier<StepRepairs> repairs;
    private final Clock clock;

    /** @param repairs asked late, as the registry it checks against holds this step's workflow */
    ExamineStep(RepairStore store, Supplier<StepRepairs> repairs, Clock clock) {
        this.store = store;
        this.repairs = repairs;
        this.clock = clock;
    }

    @Override
    public StepResult execute(StepContext context) {
        StepDied died = StepDied.parse(context.inputJson());
        return store.deadStep(died.runId(), died.stepName())
                .flatMap(step -> repairs.get().of(step.workflow())
                        .map(repair -> writing(step, repair.examine(step))))
                .orElseGet(() -> new StepResult(OUTPUT, List.of(), () -> { }));
    }

    private StepResult writing(FailedStep step, RepairOutcome outcome) {
        return new StepResult(OUTPUT, List.of(), () -> {
            // The owner may have retried the run while it was being examined.
            if (store.lockIfStillDead(step)) {
                record(step, outcome);
            }
        });
    }

    private void record(FailedStep step, RepairOutcome outcome) {
        switch (outcome) {
            case RepairOutcome.Proposed proposed -> store.insert(step, RepairStatus.PROPOSED,
                    proposed.signature(), proposed.proposedBy(), null, proposed.patchJson(),
                    proposed.evidenceJson());
            case RepairOutcome.NotRepairable fault ->
                    notRepairable(step, fault.signature(), fault.reason());
            case RepairOutcome.RetryLater later -> retryOnce(step, later);
        }
    }

    private void retryOnce(FailedStep step, RepairOutcome.RetryLater later) {
        if (store.hasRetried(step.runId())) {
            notRepairable(step, "failed-again", "It failed again after its one automatic retry");
            return;
        }
        store.insert(step, RepairStatus.RETRIED, null, null, null, null, null);
        store.retry(step.runId(), Timestamps.now(clock).plus(Delays.deferral(later.after())));
    }

    private void notRepairable(FailedStep step, String signature, String reason) {
        store.insert(step, RepairStatus.NOT_REPAIRABLE, signature, null, reason, null, null);
    }
}
