package com.financeengine.engine.api;

import java.time.Duration;

/** The step could not run for an outside reason. It waits, and no attempt is used. */
public class StepDeferredException extends RuntimeException {

    private final Duration delay;

    public StepDeferredException(String reason, Duration delay) {
        super(reason);
        this.delay = delay;
    }

    public Duration delay() {
        return delay;
    }
}
