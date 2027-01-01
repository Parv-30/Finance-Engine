package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The Direct Growth funds and their prices, for comparing them (RFC 0004). Read only. */
public interface FundCatalogue {

    /** All the stored Direct Growth funds, closed ones included, by scheme code. */
    List<ListedFund> directGrowthFunds();

    /**
     * Counts of open-ended funds left out of {@link #directGrowthFunds} for one of the
     * {@link LeftOutReason reasons}, among those priced on or after the date.
     */
    List<LeftOut> leftOut(LocalDate pricedSince);

    /** The dates for which every Direct Growth fund's prices are stored; empty until history exists. */
    Optional<LoadedRange> loadedRange();

    /**
     * Changes whenever a stored price or fund detail does, so that a result worked out from them
     * is still good only while this is the same. Read it before the prices.
     */
    long priceRevision();

    /**
     * The stored prices from {@code from} to {@code to}, both included, by date. A fund without a
     * price in them has no entry.
     */
    Map<Integer, List<NavPoint>> series(List<Integer> schemeCodes, LocalDate from, LocalDate to);
}
