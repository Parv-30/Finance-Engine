package com.financeengine.engine.api;

import java.util.UUID;

public class RunNotFoundException extends RuntimeException {

    public RunNotFoundException(UUID runId) {
        super("No run has the id " + runId);
    }
}
