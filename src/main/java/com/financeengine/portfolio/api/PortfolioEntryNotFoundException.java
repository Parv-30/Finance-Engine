package com.financeengine.portfolio.api;

/** There is no such SIP or transaction. The message is safe to show and holds no amount. */
public class PortfolioEntryNotFoundException extends RuntimeException {

    public PortfolioEntryNotFoundException(String reason) {
        super(reason);
    }
}
