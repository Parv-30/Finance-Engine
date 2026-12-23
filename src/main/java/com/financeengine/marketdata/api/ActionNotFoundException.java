package com.financeengine.marketdata.api;

public class ActionNotFoundException extends RuntimeException {

    public ActionNotFoundException(long id) {
        super("No corporate action " + id);
    }
}
