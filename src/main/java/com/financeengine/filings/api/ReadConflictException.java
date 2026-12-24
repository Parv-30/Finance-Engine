package com.financeengine.filings.api;

public class ReadConflictException extends RuntimeException {

    public ReadConflictException(String message) {
        super(message);
    }
}
