package com.financeengine.filings.api;

/** The document does not allow this. The message is safe to show. */
public class DocumentConflictException extends RuntimeException {

    public DocumentConflictException(String reason) {
        super(reason);
    }
}
