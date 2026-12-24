package com.financeengine.filings.internal.extract;

import com.financeengine.filings.internal.statement.Item;

/**
 * Why something was not read or cannot be trusted.
 *
 * @param item null if the problem is not about one item
 */
public record Problem(Kind kind, Item item, String detail) {

    public enum Kind {
        UNIT, YEAR_HEADING, LABEL_TWICE, PART_MISSING, NUMBER, ALTERNATIVES_DIFFER, SECTION_SUM,
        EPS_SHARES, READINGS_DIFFER, WRAPPED_LABEL, TAX_LINE, HEADING, ENTITY, SHARE_AFTER_PROFIT
    }
}
