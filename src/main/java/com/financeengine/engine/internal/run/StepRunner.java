package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.internal.registry.WorkflowRegistry;
import com.financeengine.engine.internal.run.HandlerExecution.Abandoned;
import com.financeengine.engine.internal.run.HandlerExecution.Outcome;
import com.financeengine.engine.internal.run.HandlerExecution.Returned;
import com.financeengine.engine.internal.run.HandlerExecution.Threw;
import com.financeengine.engine.internal.run.HandlerExecution.TimedOut;
import com.financeengine.platform.trace.TraceContext;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Claims one step, runs its handler outside any transaction and records how it ended. */
@Component
public class StepRunner {

    private static final Logger log = LoggerFactory.getLogger(StepRunner.class);

    private final WorkflowRegistry registry;
    private final StepClaimer claimer;
    private final StepCompleter completer;

    public StepRunner(WorkflowRegistry registry, StepClaimer claimer, StepCompleter completer) {
        this.registry = registry;
        this.claimer = claimer;
        this.completer = completer;
    }

    /** @return false if no step was due */
    public boolean runNextStep(String workerId, LeaseTerms lease, ShutdownSignal shutdown) {
        Optional<ClaimedStep> claimed = claimer.claim(workerId, lease.duration());
        claimed.ifPresent(step -> TraceContext.runWith(step.traceId(), () -> run(step, lease, shutdown)));
        return claimed.isPresent();
    }

    void run(ClaimedStep step, LeaseTerms lease, ShutdownSignal shutdown) {
        boolean interrupted = false;
        Duration overran = null;
        Throwable failure = null;
        try {
            try {
                StepDefinition definition = StepDefinitions.require(registry, step);
                Outcome outcome = HandlerExecution.run(step, definition, lease.heartbeat(),
                        () -> heartbeat(step, lease.duration()), shutdown);
                // The pool refuses connections to an interrupted thread, so the flag waits.
                interrupted = Thread.interrupted();
                switch (outcome) {
                    case Returned returned -> completer.complete(step, returned.result());
                    case Threw threw -> failure = threw.failure();
                    case TimedOut timedOut -> overran = definition.timeout();
                    case Abandoned abandoned -> log.warn("Step {} of run {} was abandoned and nothing "
                            + "is recorded for it", step.stepName(), step.runId());
                }
            } catch (Exception | Error thrown) {
                interrupted |= Thread.interrupted();
                failure = thrown;
            }
            // Outside the try: if this cannot be recorded, it must not be recorded as a failure instead.
            if (overran != null) {
                completer.timeOut(step, overran);
            }
            if (failure != null) {
                record(step, failure);
                if (failure instanceof Error error) {
                    throw error;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // A missed heartbeat is not the step's failure: the lease outlasts several.
    private boolean heartbeat(ClaimedStep step, Duration lease) {
        try {
            boolean held = claimer.extendLease(step, lease);
            if (!held) {
                log.warn("Step {} of run {} has lost its lease", step.stepName(), step.runId());
            }
            return held;
        } catch (RuntimeException e) {
            log.warn("Could not extend the lease of step {} of run {}: {}", step.stepName(), step.runId(),
                    e.getClass().getName());
            return true;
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
