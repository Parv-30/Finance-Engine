package com.financeengine.portfolio.api;

/** A value in the request is not acceptable. The message is safe to show and holds no amount. */
public class InvalidPortfolioEntryException extends RuntimeException {

    public InvalidPortfolioEntryException(String reason) {
        super(reason);
    }
}
