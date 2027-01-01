package com.financeengine.portfolio.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The owner's SIPs and transactions and the figures worked out from them.
 *
 * <p>A request with a value that is not acceptable throws {@link InvalidPortfolioEntryException},
 * an unknown ID {@link PortfolioEntryNotFoundException}, and a change that the other entries do not
 * allow {@link PortfolioConflictException}. A refused request changes nothing.
 */
public interface Portfolio {

    /** Oldest first. */
    List<Sip> sips();

    /**
     * Also creates and allots the installments that have already fallen due. A request whose key has
     * already added an entry returns that entry, or is a conflict if it asks for something else; so
     * too for a transaction.
     */
    Sip addSip(NewSip sip);

    /**
     * Sets the amount and the end date from today: earlier installments stay as they are.
     *
     * @param endDate null for no end
     */
    Sip updateSip(UUID id, BigDecimal amount, LocalDate endDate);

    /** By trade date. */
    List<Transaction> transactions();

    Transaction addTransaction(NewTransaction transaction);

    Transaction updateTransaction(UUID id, TransactionChange change);

    /**
     * Confirms these SIP payments, all or none. One already confirmed stays as it is; a failed or
     * skipped one is a conflict, and one that no SIP created is invalid.
     */
    void confirmPayments(List<UUID> ids);

    /** Only for a transaction that does not come from a SIP; a SIP's is skipped instead. */
    void deleteTransaction(UUID id);

    /** What was done to one SIP or transaction, oldest first; a deleted one keeps its history. */
    List<EntryChange> changes(UUID entryId);

    PortfolioSummary summary();

    /** Amount invested and value on each date for which every fund then held has a recent price. */
    List<HistoryPoint> history();
}
