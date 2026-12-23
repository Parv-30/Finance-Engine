package com.financeengine.marketdata.api;

/** The decision is not allowed for this row. The message is safe to show to the owner. */
public class HeldRowNotAllowedException extends RuntimeException {

    public HeldRowNotAllowedException(String reason) {
        super(reason);
    }
}
