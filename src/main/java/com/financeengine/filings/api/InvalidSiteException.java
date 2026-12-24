package com.financeengine.filings.api;

/** A value of a site entry is missing or not acceptable. The message is safe to show. */
public class InvalidSiteException extends RuntimeException {

    public InvalidSiteException(String reason) {
        super(reason);
    }
}
