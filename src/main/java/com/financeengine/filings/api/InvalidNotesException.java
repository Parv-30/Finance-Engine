package com.financeengine.filings.api;

/** The pages asked for are not acceptable. */
public class InvalidNotesException extends RuntimeException {

    public InvalidNotesException(String message) {
        super(message);
    }
}
