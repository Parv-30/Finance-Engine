package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.internal.nav.parse.NavParser;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Which rows held as unreadable now have nothing left to review: the line reads today, and the price
 * it states for its scheme and date is the stored one.
 */
final class StoredSinceHeld {

    private StoredSinceHeld() {
    }

    static List<Long> ids(List<HeldEntry> rows, Map<NavKey, BigDecimal> stored) {
        return rows.stream().filter(entry -> isStored(entry, stored)).map(HeldEntry::id).toList();
    }

    private static boolean isStored(HeldEntry entry, Map<NavKey, BigDecimal> stored) {
        return NavParser.row(entry.layout(), entry.lineNumber(), entry.rawLine())
                .filter(row -> {
                    BigDecimal price = stored.get(NavKey.of(row));
                    return price != null && price.compareTo(row.nav()) == 0;
                })
                .isPresent();
    }
}
