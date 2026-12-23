package com.financeengine.engine.api;

import java.util.UUID;

/** Only a failed run can be retried. */
public class RunNotFailedException extends RuntimeException {

    public RunNotFailedException(UUID runId) {
        super("Run " + runId + " has not failed");
    }
}
