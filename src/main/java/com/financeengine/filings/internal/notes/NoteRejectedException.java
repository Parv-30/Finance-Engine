package com.financeengine.filings.internal.notes;

/** The reply is not kept. The message never repeats the reply. */
class NoteRejectedException extends RuntimeException {

    NoteRejectedException(String reason) {
        super("The model's reply was rejected: " + reason);
    }
}
