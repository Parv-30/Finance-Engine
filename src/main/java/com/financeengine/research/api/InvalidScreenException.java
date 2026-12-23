package com.financeengine.research.api;

/** Rules, a name, a date or a limit that cannot be used. */
public class InvalidScreenException extends RuntimeException {

    public InvalidScreenException(String message) {
        super(message);
    }
}
