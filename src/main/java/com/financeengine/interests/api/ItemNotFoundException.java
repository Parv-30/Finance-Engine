package com.financeengine.interests.api;

/** There is no such company or fund. */
public class ItemNotFoundException extends RuntimeException {

    public ItemNotFoundException(String message) {
        super(message);
    }
}
