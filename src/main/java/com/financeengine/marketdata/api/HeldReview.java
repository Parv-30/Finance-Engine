package com.financeengine.marketdata.api;

import java.util.List;

/** The owner's decisions on held rows (ADR 0017). Only accepting a row may replace a stored price. */
public interface HeldReview {

    /** The open rows first, each group newest first, at most {@code limit} rows in all. */
    List<HeldRow> rows(int limit);

    /**
     * Makes the row's price the stored one. Only a row that differs from a stored price or is in a
     * conflict, with a price above zero, can be accepted; a rejected row still can be. The other
     * open rows of a conflict are rejected.
     *
     * @throws HeldRowNotFoundException if there is no such row
     * @throws HeldRowNotAllowedException if the row cannot be accepted; nothing is changed
     */
    void accept(long id);

    /**
     * Marks an undecided row as rejected. No price changes.
     *
     * @throws HeldRowNotFoundException if there is no such row
     * @throws HeldRowNotAllowedException if the row is already decided
     */
    void reject(long id);
}
