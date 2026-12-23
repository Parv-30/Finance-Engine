package com.financeengine.engine.internal.run;

import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.platform.trace.TraceContext;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/**
 * Runs a handler on its own virtual thread and waits for it, up to its timeout. Whichever comes
 * first, the handler's end, the timeout or shutdown, decides the outcome; anything the handler
 * does after that is ignored.
 */
final class HandlerExecution {

    sealed interface Outcome {
    }

    record Returned(StepResult result) implements Outcome {
    }

    record Threw(Throwable failure) implements Outcome {
    }

    record TimedOut() implements Outcome {
    }

    /** Shutdown, an interrupt of the worker or a lost lease: nothing is recorded. */
    record Abandoned() implements Outcome {
    }

    // Keeps the deadline arithmetic from overflowing.
    private static final Duration LONGEST = Duration.ofDays(365);

    private HandlerExecution() {
    }

    /**
     * If the calling thread is interrupted while waiting, it is still interrupted on return.
     *
     * @param heartbeat returns false once the lease is lost, which ends the wait
     */
    static Outcome run(ClaimedStep step, StepDefinition definition, Duration heartbeatEvery,
            BooleanSupplier heartbeat, ShutdownSignal shutdown) {
        CompletableFuture<Outcome> outcome = new CompletableFuture<>();
        try (ShutdownSignal.Watch watch = shutdown.watch(() -> outcome.complete(new Abandoned()))) {
            if (outcome.isDone()) {
                return outcome.join();
            }
            long deadline = System.nanoTime() + nanos(definition.timeout());
            Thread handler = Thread.ofVirtual()
                    .name("step-" + step.stepRunId())
                    .start(() -> execute(step, definition, deadline, outcome));
            try {
                await(outcome, deadline, heartbeatEvery, heartbeat);
                return outcome.join();
            } finally {
                Outcome reached = outcome.getNow(null);
                if (!(reached instanceof Returned || reached instanceof Threw)) {
                    handler.interrupt();
                }
            }
        }
    }

    private static void execute(ClaimedStep step, StepDefinition definition, long deadline,
            CompletableFuture<Outcome> outcome) {
        Outcome ended;
        try {
            ended = new Returned(TraceContext.callWith(step.traceId(),
                    () -> definition.handler().execute(step.context())));
        } catch (Throwable failure) {
            // Everything, so that the waiting worker hears of it.
            ended = new Threw(failure);
        }
        // Judged here: a worker held up by a slow heartbeat would otherwise not see the overrun.
        outcome.complete(System.nanoTime() - deadline > 0 ? new TimedOut() : ended);
    }

    private static void await(CompletableFuture<Outcome> outcome, long deadline, Duration heartbeatEvery,
            BooleanSupplier heartbeat) {
        try {
            while (!outcome.isDone()) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    outcome.complete(new TimedOut());
                } else if (!endsWithin(outcome, Math.min(left, nanos(heartbeatEvery)))
                        && deadline - System.nanoTime() > 0
                        && !heartbeat.getAsBoolean()) {
                    outcome.complete(new Abandoned());
                }
            }
        } catch (InterruptedException e) {
            outcome.complete(new Abandoned());
            Thread.currentThread().interrupt();
        }
    }

    private static boolean endsWithin(CompletableFuture<Outcome> outcome, long nanos) throws InterruptedException {
        try {
            outcome.get(nanos, TimeUnit.NANOSECONDS);
            return true;
        } catch (TimeoutException e) {
            return false;
        } catch (ExecutionException e) {
            throw new IllegalStateException("An outcome is never completed exceptionally", e);
        }
    }

    private static long nanos(Duration duration) {
        return (duration.compareTo(LONGEST) > 0 ? LONGEST : duration).toNanos();
    }
}
