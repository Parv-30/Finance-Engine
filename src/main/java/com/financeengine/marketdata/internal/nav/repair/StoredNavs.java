package com.financeengine.marketdata.internal.nav.repair;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;

/** The stored funds and prices a new reading is compared with. Reads only. */
interface StoredNavs {

    /** The funds of these codes that are stored with a price. */
    Map<Integer, Fund> funds(Collection<Integer> schemeCodes);

    /** The stored prices of these funds and dates. */
    Map<Key, BigDecimal> prices(Collection<Key> keys);

    record Fund(String name, String plan, String option, String isinGrowth, String isinReinvestment,
            LocalDate lastDate, BigDecimal lastNav) {
    }

    record Key(int schemeCode, LocalDate date) {
    }
}
