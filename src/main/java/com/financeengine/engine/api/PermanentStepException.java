package com.financeengine.engine.api;

/** The step failed in a way that retrying cannot fix. */
public class PermanentStepException extends RuntimeException {

    public PermanentStepException(String message) {
        super(message);
    }

    public PermanentStepException(String message, Throwable cause) {
        super(message, cause);
    }
}
