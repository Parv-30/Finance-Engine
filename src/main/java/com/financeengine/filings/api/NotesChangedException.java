package com.financeengine.filings.api;

/** The text is no longer the one the owner saw. */
public class NotesChangedException extends RuntimeException {

    public NotesChangedException() {
        super("The text changed since it was previewed");
    }
}
