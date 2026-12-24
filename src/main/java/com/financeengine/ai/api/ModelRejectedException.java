package com.financeengine.ai.api;

/** Repeating the request will not help. */
public class ModelRejectedException extends RuntimeException {

    public ModelRejectedException(String message) {
        super(message);
    }
}
