package com.financeengine.marketdata.api;

/** The job request is not allowed now. The message is safe to show to the owner. */
public class NavJobNotAllowedException extends RuntimeException {

    public NavJobNotAllowedException(String reason) {
        super(reason);
    }
}
