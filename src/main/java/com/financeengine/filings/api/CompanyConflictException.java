package com.financeengine.filings.api;

/** The other companies do not allow this change. The message is safe to show. */
public class CompanyConflictException extends RuntimeException {

    public CompanyConflictException(String reason) {
        super(reason);
    }
}
