package com.financeengine.marketdata.api;

public class HeldRowNotFoundException extends RuntimeException {

    public HeldRowNotFoundException(long id) {
        super("There is no held row " + id);
    }
}
