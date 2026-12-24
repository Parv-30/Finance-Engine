package com.financeengine.marketdata.api;

/**
 * What the owner decided about a held row. A load also sets ACCEPTED, on a row held for an unreadable
 * NAV once the price its line states is stored; the owner cannot accept such a row.
 */
public enum Resolution {
    ACCEPTED,
    REJECTED
}
