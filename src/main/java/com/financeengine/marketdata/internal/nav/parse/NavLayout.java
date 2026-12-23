package com.financeengine.marketdata.internal.nav.parse;

/** The two file layouts: the same eight fields in a different order, each with its own header. */
public enum NavLayout {

    LATEST("Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option;"
            + "Net Asset Value;Date", 3, 1),

    HISTORY("Scheme Code;Scheme Name;Plan;Option;ISIN Div Payout/ISIN Growth;ISIN Div Reinvestment;"
            + "Net Asset Value;Date", 1, 4);

    static final int FIELD_COUNT = 8;
    static final int SCHEME_CODE = 0;
    static final int NAV = 6;
    static final int DATE = 7;

    final String header;
    /** Followed by the plan and the option. */
    final int name;
    /** Followed by the reinvestment ISIN. */
    final int isinGrowth;

    NavLayout(String header, int name, int isinGrowth) {
        this.header = header;
        this.name = name;
        this.isinGrowth = isinGrowth;
    }
}
