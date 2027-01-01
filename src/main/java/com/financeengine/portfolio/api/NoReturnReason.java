package com.financeengine.portfolio.api;

/** Why there is no yearly return to show. */
public enum NoReturnReason {
    /** A fund with units has no price. */
    NO_PRICE,
    NOTHING_COUNTED,
    /** Money has only been paid in, or only received. */
    ONE_WAY,
    SAME_DAY,
    /** No recent date has a price for every held fund, so they cannot be valued together. */
    NO_COMMON_DATE,
    /** Money moved after the latest date on which every held fund has a price. */
    TRADE_AFTER_COMMON_DATE,
    /** A rate above the searched range. */
    TOO_HIGH,
    /** A rate below the searched range: close to losing everything when spread over a year. */
    TOO_LOW,
    /** No rate fits, as buying and selling can leave it. */
    NO_ANSWER,
    /** Buying and selling let more than one rate fit, so none is picked. */
    SEVERAL_ANSWERS
}
