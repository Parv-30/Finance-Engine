package com.financeengine.research.internal.explain;

/** The message is in our own words: it never repeats the reply. */
class ReplyRejectedException extends RuntimeException {

    ReplyRejectedException(String reason) {
        super("The reply was rejected: " + reason);
    }
}
