package com.financeengine.marketdata.api;

/** Which funds a job stores the prices of. */
public enum NavJobScope {
    /** The funds the owner holds, which are the followed ones. */
    HELD,
    /** The followed funds and every Direct Growth fund (ADR 0022). */
    DIRECT_GROWTH
}
