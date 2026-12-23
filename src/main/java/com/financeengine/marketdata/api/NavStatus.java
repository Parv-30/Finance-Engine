package com.financeengine.marketdata.api;

import java.util.List;

/** What NAV collection has stored and held. Read only. */
public interface NavStatus {

    NavSummary summary();

    /** The newest held rows first, at most {@code limit} of them. */
    List<HeldNav> held(int limit);
}
