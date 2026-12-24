package com.financeengine.filings.api;

/** A value or a file is not acceptable. The message is safe to show. */
public class InvalidStatementException extends RuntimeException {

    public InvalidStatementException(String reason) {
        super(reason);
    }
}
