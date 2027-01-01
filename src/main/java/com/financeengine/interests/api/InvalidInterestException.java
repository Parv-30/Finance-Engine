package com.financeengine.interests.api;

/** A request that names something impossible: a hint, a limit or a topic. */
public class InvalidInterestException extends RuntimeException {

    public InvalidInterestException(String message) {
        super(message);
    }
}
