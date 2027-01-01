package com.financeengine.marketdata.internal.nav.parse;

/**
 * Why a row is held for review. The text is stored, and is part of what makes a held row unique,
 * so changing it would hold old lines a second time.
 */
public enum HoldReason {

    WRONG_FIELD_COUNT("wrong field count"),
    BAD_SCHEME_CODE("scheme code is not an integer"),
    BAD_NAV("NAV is not a decimal of zero or more"),
    BAD_DATE("date does not parse"),
    FUTURE_DATE("date is after today"),
    DIFFERS_FROM_STORED("differs from the stored NAV"),
    CONFLICTING_PRICES("conflicting prices for this scheme and date"),
    ZERO_AFTER_PRICE("zero NAV after a real price"),
    PRICE_JUMP("price moved too far from the earlier price");

    private final String text;

    HoldReason(String text) {
        this.text = text;
    }

    public String text() {
        return text;
    }
}
