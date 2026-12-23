package com.financeengine.filings.internal.statement;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** The canonical items. Only money is in the statement's unit; the others are unscaled. */
public enum Item {

    REVENUE,
    OTHER_INCOME,
    TOTAL_EXPENSES,
    FINANCE_COSTS,
    DEPRECIATION,
    EXCEPTIONAL_ITEMS,
    PROFIT_BEFORE_TAX,
    TAX,
    OTHER_AFTER_TAX,
    PROFIT_AFTER_TAX,
    PROFIT_OWNERS,
    EPS_BASIC(Kind.PER_SHARE),
    EPS_DILUTED(Kind.PER_SHARE),
    TOTAL_ASSETS,
    EQUITY,
    MINORITY_INTEREST,
    TOTAL_LIABILITIES,
    BORROWINGS_LONG,
    BORROWINGS_SHORT,
    CASH,
    OPERATING_CASH_FLOW,
    SHARES_OUTSTANDING(Kind.COUNT),
    FACE_VALUE(Kind.PER_SHARE),
    ADVANCES,
    INTEREST_EARNED,
    INTEREST_EXPENDED,
    GROSS_NPA_PERCENT(Kind.PERCENT),
    NET_NPA_PERCENT(Kind.PERCENT),
    CAPITAL_ADEQUACY_PERCENT(Kind.PERCENT);

    public enum Kind {
        MONEY, PER_SHARE, PERCENT, COUNT
    }

    private final Kind kind;

    Item() {
        this(Kind.MONEY);
    }

    Item(Kind kind) {
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    /** The name of the item in a sheet. */
    public String code() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Item> ofCode(String code) {
        return Arrays.stream(values()).filter(item -> item.code().equals(code)).findFirst();
    }
}
