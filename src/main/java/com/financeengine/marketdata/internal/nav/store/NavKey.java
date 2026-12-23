package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.NavRow;
import java.time.LocalDate;
import java.util.Comparator;

/** What one stored NAV is identified by. */
record NavKey(int schemeCode, LocalDate date) implements Comparable<NavKey> {

    private static final Comparator<NavKey> ORDER =
            Comparator.comparingInt(NavKey::schemeCode).thenComparing(NavKey::date);

    static NavKey of(NavRow row) {
        return new NavKey(row.schemeCode(), row.date());
    }

    @Override
    public int compareTo(NavKey other) {
        return ORDER.compare(this, other);
    }
}
