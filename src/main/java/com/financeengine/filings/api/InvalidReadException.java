package com.financeengine.filings.api;

public class InvalidReadException extends RuntimeException {

    public InvalidReadException(String message) {
        super(message);
    }
}
