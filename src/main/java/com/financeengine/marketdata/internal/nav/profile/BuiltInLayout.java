package com.financeengine.marketdata.internal.nav.profile;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;

/** The header and column order of a built-in layout, as the parser reads them. A test keeps them equal. */
record BuiltInLayout(String header, ReadingProfile.Columns columns) {

    private static final BuiltInLayout LATEST = new BuiltInLayout(
            "Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option;"
                    + "Net Asset Value;Date",
            new ReadingProfile.Columns(1, 2, 3, 4, 5, 6, 7, 8));

    private static final BuiltInLayout HISTORY = new BuiltInLayout(
            "Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;"
                    + "Net Asset Value;Date",
            new ReadingProfile.Columns(1, 5, 6, 2, 3, 4, 7, 8));

    static BuiltInLayout of(NavLayout layout) {
        return switch (layout) {
            case LATEST -> LATEST;
            case HISTORY -> HISTORY;
        };
    }
}
