package com.financeengine.filings.internal.statement;

import static com.financeengine.filings.internal.statement.Item.EQUITY;
import static com.financeengine.filings.internal.statement.Item.EXCEPTIONAL_ITEMS;
import static com.financeengine.filings.internal.statement.Item.MINORITY_INTEREST;
import static com.financeengine.filings.internal.statement.Item.OTHER_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.OTHER_INCOME;
import static com.financeengine.filings.internal.statement.Item.PROFIT_AFTER_TAX;
import static com.financeengine.filings.internal.statement.Item.PROFIT_BEFORE_TAX;
import static com.financeengine.filings.internal.statement.Item.REVENUE;
import static com.financeengine.filings.internal.statement.Item.TAX;
import static com.financeengine.filings.internal.statement.Item.TOTAL_ASSETS;
import static com.financeengine.filings.internal.statement.Item.TOTAL_EXPENSES;
import static com.financeengine.filings.internal.statement.Item.TOTAL_LIABILITIES;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The checks on a statement. Any hold keeps it from being accepted without the owner. */
public final class StatementChecks {

    // In units of the reported scale, to allow for rounding in the printed figures.
    private static final BigDecimal TOLERANCE = BigDecimal.valueOf(2);
    private static final BigDecimal JUMP = BigDecimal.valueOf(50);

    private StatementChecks() {
    }

    /**
     * @param previous the last accepted year before this one, of the same company and basis
     */
    public static List<Hold> check(ReportingKind kind, Basis basis, Amounts current, Optional<Amounts> previous) {
        List<Hold> holds = new ArrayList<>();
        for (Item item : kind.requiredItems(basis)) {
            if (!current.values().containsKey(item)) {
                holds.add(new Hold(Check.MISSING_ITEM, item.code() + " is missing"));
            }
        }
        checkSums(kind, current.values(), holds);
        previous.ifPresent(before -> checkScale(current, before, holds));
        return holds;
    }

    /**
     * The items inside a statement sum that holds to half of the last printed place of its total, and
     * would not without them. Rounding that the checks allow is not enough to witness a figure.
     */
    public static Set<Item> witnessed(ReportingKind kind, Map<Item, BigDecimal> values) {
        Set<Item> witnessed = EnumSet.noneOf(Item.class);
        if (known(values, TOTAL_ASSETS, EQUITY, TOTAL_LIABILITIES)) {
            List<Item> terms = new ArrayList<>(List.of(EQUITY, TOTAL_LIABILITIES));
            // As in the check: a bank may have its minority interest inside the liabilities.
            boolean inside = kind == ReportingKind.BANK
                    && agree(values.get(TOTAL_ASSETS), values.get(EQUITY).add(values.get(TOTAL_LIABILITIES)));
            if (!inside) {
                terms.add(MINORITY_INTEREST);
            }
            witness(values, TOTAL_ASSETS, terms, List.of(), witnessed);
        }
        if (known(values, REVENUE, OTHER_INCOME, TOTAL_EXPENSES, PROFIT_BEFORE_TAX)) {
            witness(values, PROFIT_BEFORE_TAX, List.of(REVENUE, OTHER_INCOME, EXCEPTIONAL_ITEMS),
                    List.of(TOTAL_EXPENSES), witnessed);
        }
        if (known(values, PROFIT_BEFORE_TAX, TAX, PROFIT_AFTER_TAX)) {
            witness(values, PROFIT_AFTER_TAX, List.of(PROFIT_BEFORE_TAX, OTHER_AFTER_TAX), List.of(TAX),
                    witnessed);
        }
        return witnessed;
    }

    private static void witness(Map<Item, BigDecimal> values, Item total, List<Item> added, List<Item> taken,
            Set<Item> witnessed) {
        Map<Item, BigDecimal> parts = new EnumMap<>(Item.class);
        parts.put(total, values.get(total));
        added.forEach(item -> parts.put(item, orZero(values, item).negate()));
        taken.forEach(item -> parts.put(item, orZero(values, item)));
        BigDecimal left = parts.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal half = values.get(total).ulp().divide(BigDecimal.valueOf(2));
        if (left.abs().compareTo(half) <= 0) {
            parts.forEach((item, part) -> {
                if (values.containsKey(item) && left.subtract(part).abs().compareTo(half) > 0) {
                    witnessed.add(item);
                }
            });
        }
    }

    private static void checkSums(ReportingKind kind, Map<Item, BigDecimal> values, List<Hold> holds) {
        if (known(values, TOTAL_ASSETS, EQUITY, TOTAL_LIABILITIES)) {
            BigDecimal assets = values.get(TOTAL_ASSETS);
            BigDecimal claims = values.get(EQUITY).add(values.get(TOTAL_LIABILITIES));
            // A bank may print its minority interest inside the liabilities.
            if (kind != ReportingKind.BANK || !agree(assets, claims)) {
                compare(assets, claims.add(orZero(values, MINORITY_INTEREST)), Check.BALANCE_SHEET,
                        "total_assets is not equity, minority interest and liabilities", holds);
            }
        }
        if (known(values, REVENUE, OTHER_INCOME, TOTAL_EXPENSES, PROFIT_BEFORE_TAX)) {
            compare(values.get(PROFIT_BEFORE_TAX),
                    values.get(REVENUE).add(values.get(OTHER_INCOME)).subtract(values.get(TOTAL_EXPENSES))
                            .add(orZero(values, EXCEPTIONAL_ITEMS)),
                    Check.PROFIT_BEFORE_TAX, "profit_before_tax does not follow from income and expenses", holds);
        }
        if (known(values, PROFIT_BEFORE_TAX, TAX, PROFIT_AFTER_TAX)) {
            compare(values.get(PROFIT_AFTER_TAX),
                    values.get(PROFIT_BEFORE_TAX).subtract(values.get(TAX)).add(orZero(values, OTHER_AFTER_TAX)),
                    Check.PROFIT_AFTER_TAX, "profit_after_tax does not follow from profit before tax", holds);
        }
    }

    // A sum with an unknown term is not judged; the missing item holds the statement.
    private static boolean known(Map<Item, BigDecimal> values, Item... items) {
        return List.of(items).stream().allMatch(values::containsKey);
    }

    // Only for the three terms that a statement leaves out when there is nothing to report.
    private static BigDecimal orZero(Map<Item, BigDecimal> values, Item item) {
        return values.getOrDefault(item, BigDecimal.ZERO);
    }

    private static void compare(BigDecimal reported, BigDecimal sum, Check check, String reason, List<Hold> holds) {
        if (!agree(reported, sum)) {
            holds.add(new Hold(check, reason));
        }
    }

    private static boolean agree(BigDecimal reported, BigDecimal sum) {
        return reported.subtract(sum).abs().compareTo(TOLERANCE) <= 0;
    }

    private static void checkScale(Amounts current, Amounts previous, List<Hold> holds) {
        for (Item item : Item.values()) {
            BigDecimal now = current.values().get(item);
            BigDecimal before = previous.values().get(item);
            if (item.kind() == Item.Kind.MONEY && now != null && before != null
                    && jumped(now.multiply(current.unitScale()), before.multiply(previous.unitScale()))) {
                holds.add(new Hold(Check.SCALE_JUMP,
                        item.code() + " is more than 50 times apart from the year before"));
            }
        }
    }

    // A zero on either side says nothing about the unit.
    private static boolean jumped(BigDecimal now, BigDecimal before) {
        if (now.signum() == 0 || before.signum() == 0) {
            return false;
        }
        BigDecimal larger = now.abs().max(before.abs());
        BigDecimal smaller = now.abs().min(before.abs());
        return larger.compareTo(smaller.multiply(JUMP)) > 0;
    }
}
