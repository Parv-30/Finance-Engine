package com.financeengine.marketdata.internal.nav.repair;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;

/** The header lines the parser accepts. A test keeps them equal to the parser's. */
final class BuiltInHeaders {

    static final String LATEST = "Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;"
            + "Plan;Option;Net Asset Value;Date";

    static final String HISTORY = "Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;"
            + "ISIN Div Reinvestment;Net Asset Value;Date";

    private BuiltInHeaders() {
    }

    static String of(NavLayout layout) {
        return switch (layout) {
            case LATEST -> LATEST;
            case HISTORY -> HISTORY;
        };
    }
}
