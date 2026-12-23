package com.financeengine.portfolio.api;

/** The other entries do not allow this change. The message is safe to show and holds no amount. */
public class PortfolioConflictException extends RuntimeException {

    public PortfolioConflictException(String reason) {
        super(reason);
    }
}
