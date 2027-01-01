package com.financeengine.interests.api;

/** The graph is switched off or has no password. */
public class GraphOffException extends RuntimeException {

    public GraphOffException(String message) {
        super(message);
    }
}
