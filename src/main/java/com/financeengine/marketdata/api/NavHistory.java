package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The stored funds and their prices. Only {@link #follow} writes. */
public interface NavHistory {

    int MAX_SEARCH_LIMIT = 50;

    /**
     * Funds whose name holds the text, or whose code or ISIN is the text, ignoring case. Exact code
     * and ISIN matches come first, the rest by name.
     *
     * @param limit 1 to {@value #MAX_SEARCH_LIMIT}
     */
    List<Scheme> search(String text, int limit);

    Optional<Scheme> scheme(int schemeCode);

    /** The newest stored price. */
    Optional<NavPoint> latest(int schemeCode);

    /** The stored prices from {@code from} to {@code to}, both included, by date. */
    List<NavPoint> series(int schemeCode, LocalDate from, LocalDate to);

    /**
     * The price a purchase made on {@code tradeDate} is allotted at: the first stored one dated on or
     * after it. Empty unless that is certainly the first there was: the fund's history is complete
     * from the trade date, the price is not dated after what has been covered, it is at most
     * {@code maxDays} later, and no date from the trade date up to it has conflicting prices, or an
     * unreadable or zero row, held for the fund. Held rows that do not say their fund and date are
     * not seen.
     */
    Optional<NavPoint> allotmentNav(int schemeCode, LocalDate tradeDate, int maxDays);

    /**
     * Whether the fund's price history has been loaded back to the date, by the same rule as
     * {@link #allotmentNav}. False while nothing has been collected.
     */
    boolean historyComplete(int schemeCode, LocalDate date);

    /**
     * Records that the owner holds the fund, so that its history is tracked on its own. Joins the
     * caller's transaction. Following again changes nothing. The scheme is not looked up: the
     * caller checks that it exists.
     */
    void follow(int schemeCode);
}
