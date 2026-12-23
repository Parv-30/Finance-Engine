package com.financeengine.marketdata.internal.nav.store;

import java.time.LocalDate;
import java.util.Optional;

/**
 * A checked file, ready to be stored.
 *
 * @param fromDate earliest NAV date to be inserted; empty if nothing is
 * @param toDate latest NAV date to be inserted; empty if nothing is
 * @param writes must run inside one transaction; throws if stored data has changed in a way that
 *         makes the counts wrong, so that the load can be prepared again
 */
public record NavLoad(LoadCounts counts, Optional<LocalDate> fromDate, Optional<LocalDate> toDate,
        Runnable writes) {
}
