package com.financeengine.ai.api;

import java.time.Duration;

/**
 * The model cannot answer now. A positive {@link #retryAfter()} means that nothing went wrong
 * with the request: it was held back by a limit or a pause, so a step waits that long without
 * using an attempt. Zero means that the call failed, and the caller's retry rule applies.
 */
public class ModelUnavailableException extends RuntimeException {

    private final Duration retryAfter;

    public ModelUnavailableException(String message, Duration retryAfter) {
        super(message);
        this.retryAfter = retryAfter;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}
