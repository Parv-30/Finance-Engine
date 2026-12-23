package com.financeengine.research.api;

/** Nothing supplies company figures and prices yet, so no company can be scored. */
public class ScreeningUnavailableException extends RuntimeException {

    public ScreeningUnavailableException() {
        super("Company figures and prices are not stored yet");
    }
}
