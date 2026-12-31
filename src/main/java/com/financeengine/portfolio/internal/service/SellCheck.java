package com.financeengine.portfolio.internal.service;

import com.financeengine.portfolio.api.PortfolioConflictException;
import com.financeengine.portfolio.api.Transaction;
import com.financeengine.portfolio.api.TransactionKind;
import com.financeengine.portfolio.api.TransactionStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A change may not leave a sell with more units than the fund held on its date. One that a corrected
 * price has already left short does not stand in the way of other changes.
 */
final class SellCheck {

    private SellCheck() {
    }

    /** Both lists are all of one fund's rows. */
    static void require(List<Transaction> before, List<Transaction> after, String refusal) {
        Map<UUID, BigDecimal> earlier = leftAfterSells(before);
        leftAfterSells(after).forEach((sell, left) -> {
            if (left.compareTo(earlier.getOrDefault(sell, BigDecimal.ZERO).min(BigDecimal.ZERO)) < 0) {
                throw new PortfolioConflictException(refusal);
            }
        });
    }

    /** The sells of more units than the fund held on their date. The rows are all of one fund's. */
    static List<UUID> shortSells(List<Transaction> rows) {
        Map<UUID, BigDecimal> left = leftAfterSells(rows);
        return rows.stream()
                .map(Transaction::id)
                .filter(id -> left.containsKey(id) && left.get(id).signum() < 0)
                .toList();
    }

    /** For each sell, the units held at the end of its date. */
    private static Map<UUID, BigDecimal> leftAfterSells(List<Transaction> rows) {
        List<Transaction> allotted = rows.stream()
                .filter(row -> row.status() == TransactionStatus.ALLOTTED)
                .toList();
        TreeMap<LocalDate, BigDecimal> change = new TreeMap<>();
        allotted.forEach(row -> change.merge(row.tradeDate(),
                row.kind() == TransactionKind.BUY ? row.units() : row.units().negate(), BigDecimal::add));
        BigDecimal held = BigDecimal.ZERO;
        for (var day : change.entrySet()) {
            held = held.add(day.getValue());
            day.setValue(held);
        }
        Map<UUID, BigDecimal> left = new HashMap<>();
        allotted.stream()
                .filter(row -> row.kind() == TransactionKind.SELL)
                .forEach(sell -> left.put(sell.id(), change.get(sell.tradeDate())));
        return left;
    }
}
