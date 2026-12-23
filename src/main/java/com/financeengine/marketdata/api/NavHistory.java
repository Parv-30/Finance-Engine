package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** The stored funds and their prices. Read only. */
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
}
