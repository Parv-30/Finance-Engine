package com.financeengine.engine.api;

/**
 * The work of one step. A step may run more than once, so {@code execute} writes nothing to the
 * database: it returns its changes in {@link StepResult#writes()}. Network calls set their own
 * timeouts, and calls with outside effects pass on the idempotency key.
 */
@FunctionalInterface
public interface StepHandler {

    StepResult execute(StepContext context) throws Exception;
}
