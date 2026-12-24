package com.financeengine.filings.api;

/** The statement is not in a state that allows the change. The message is safe to show. */
public class StatementConflictException extends RuntimeException {

    public StatementConflictException(String reason) {
        super(reason);
    }
}
