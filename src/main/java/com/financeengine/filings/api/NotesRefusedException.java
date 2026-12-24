package com.financeengine.filings.api;

/** Nothing may be sent: the document, its text or the model does not allow it. */
public class NotesRefusedException extends RuntimeException {

    public NotesRefusedException(String message) {
        super(message);
    }
}
