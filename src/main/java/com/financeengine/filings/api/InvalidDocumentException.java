package com.financeengine.filings.api;

/** A value given about a document is not acceptable. The message is safe to show. */
public class InvalidDocumentException extends RuntimeException {

    public InvalidDocumentException(String reason) {
        super(reason);
    }
}
