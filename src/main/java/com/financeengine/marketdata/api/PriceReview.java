package com.financeengine.marketdata.api;

import java.util.List;

/** The owner's decisions on held price lines. Only accepting one may replace a stored price. */
public interface PriceReview {

    /** The open rows first, each group newest first, at most {@code limit} rows in all. */
    List<HeldPrice> rows(int limit);

    /**
     * Makes the row's close the stored one, keeping a record of the one it replaces. Only a line with
     * a usable price that differs from the stored one, or from another line of its file, can be
     * accepted; a rejected row still can be. The other open lines of a conflict in a file are
     * rejected.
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
