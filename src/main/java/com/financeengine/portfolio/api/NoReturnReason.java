package com.financeengine.portfolio.api;

/** Why there is no yearly return to show. */
public enum NoReturnReason {
    /** A fund with units has no price. */
    NO_PRICE,
    NOTHING_COUNTED,
    /** Money has only been paid in, or only received. */
    ONE_WAY,
    SAME_DAY,
    /** A rate above the searched range. */
    TOO_HIGH,
    /** A rate below the searched range: close to losing everything when spread over a year. */
    TOO_LOW,
    /** No rate fits, as buying and selling can leave it. */
    NO_ANSWER,
    /** Buying and selling let more than one rate fit, so none is picked. */
    SEVERAL_ANSWERS
}
