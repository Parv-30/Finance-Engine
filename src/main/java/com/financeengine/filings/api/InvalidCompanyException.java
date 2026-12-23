package com.financeengine.filings.api;

/** A value is missing or not acceptable. The message is safe to show. */
public class InvalidCompanyException extends RuntimeException {

    public InvalidCompanyException(String reason) {
        super(reason);
    }
}
