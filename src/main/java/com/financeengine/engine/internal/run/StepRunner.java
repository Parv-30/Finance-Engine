package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import com.financeengine.platform.trace.TraceContext;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Claims one step, runs its handler outside any transaction and records how it ended. */
@Component
public class StepRunner {

    private final WorkflowRegistry registry;
    private final StepClaimer claimer;
    private final StepCompleter completer;

    public StepRunner(WorkflowRegistry registry, StepClaimer claimer, StepCompleter completer) {
        this.registry = registry;
        this.claimer = claimer;
        this.completer = completer;
    }

    /** @return false if no step was due */
    public boolean runNextStep(String workerId, Duration lease) {
        Optional<ClaimedStep> claimed = claimer.claim(workerId, lease);
        claimed.ifPresent(step -> TraceContext.runWith(step.traceId(), () -> run(step)));
        return claimed.isPresent();
    }

    private void run(ClaimedStep step) {
        boolean interrupted = false;
        try {
            StepResult result = StepDefinitions.require(registry, step).handler().execute(step.context());
            // The pool refuses connections to an interrupted thread, so the flag waits.
            interrupted = Thread.interrupted();
            completer.complete(step, result);
        } catch (Exception | Error failure) {
            interrupted |= Thread.interrupted() || failure instanceof InterruptedException;
            record(step, failure);
            if (failure instanceof Error error) {
                throw error;
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** If the failure cannot be recorded, neither exception is lost, and an Error stays on top. */
    private void record(ClaimedStep step, Throwable failure) {
        try {
            completer.fail(step, failure);
        } catch (RuntimeException | Error unrecorded) {
            if (failure instanceof Error error) {
                error.addSuppressed(unrecorded);
                throw error;
            }
            unrecorded.addSuppressed(failure);
            throw unrecorded;
        }
    }
}
