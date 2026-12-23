package com.financeengine.research.api;

/** The message is written for the owner and does not repeat the input. */
public class UnknownCategoryException extends IllegalArgumentException {

    public UnknownCategoryException(FundGroup group) {
        super("Unknown category for the group " + group);
    }
}
