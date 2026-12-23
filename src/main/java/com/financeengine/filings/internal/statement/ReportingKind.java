package com.financeengine.filings.internal.statement;

import static com.financeengine.filings.internal.statement.Item.ADVANCES;
import static com.financeengine.filings.internal.statement.Item.BORROWINGS_LONG;
import static com.financeengine.filings.internal.statement.Item.BORROWINGS_SHORT;
import static com.financeengine.filings.internal.statement.Item.EQUITY;
import static com.financeengine.filings.internal.statement.Item.FINANCE_COSTS;
import static com.financeengine.filings.internal.statement.Item.OTHER_INCOME;
import static com.financeengine.filings.internal.statement.Item.PROFIT_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_BEFORE_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_OWNERS;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static com.financeengine.filings.internal.statement.Item.TAX;
import static com.financeengine.filings.internal.statement.Item.TOTAL_ASSETS;
import static com.financeengine.filings.internal.statement.Item.TOTAL_EXPENSES;
import static com.financeengine.filings.internal.statement.Item.TOTAL_LIABILITIES;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * The industry of a company, as far as it decides which items a statement must have.
 *
 * <p>For a bank, {@code total_expenses} includes provisions and contingencies, so that profit before
 * tax follows from income and expenses.
 */
public enum ReportingKind {

    GENERAL(FINANCE_COSTS, BORROWINGS_LONG, BORROWINGS_SHORT),
    BANK(ADVANCES),
    NBFC(ADVANCES),
    INSURER;

    private final Set<Item> ownItems;

    ReportingKind(Item... ownItems) {
        this.ownItems = Set.of(ownItems);
    }

    public Set<Item> requiredItems(Basis basis) {
        Set<Item> required = EnumSet.of(REVENUE, OTHER_INCOME, TOTAL_EXPENSES, PROFIT_BEFORE_TAX, TAX,
                PROFIT_AFTER_TAX, TOTAL_ASSETS, EQUITY, TOTAL_LIABILITIES);
        required.addAll(ownItems);
        // A standalone statement does not print the owners' share of the profit.
        if (basis == Basis.CONSOLIDATED) {
            required.add(PROFIT_OWNERS);
        }
        return Collections.unmodifiableSet(required);
    }
}
