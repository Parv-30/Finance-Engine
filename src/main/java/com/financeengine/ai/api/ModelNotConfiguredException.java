package com.financeengine.ai.api;

/** The model is off, or has no model name or usable key. */
public class ModelNotConfiguredException extends RuntimeException {

    public ModelNotConfiguredException(String message) {
        super(message);
    }
}
