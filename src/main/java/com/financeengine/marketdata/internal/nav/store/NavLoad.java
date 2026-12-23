package com.financeengine.marketdata.internal.nav.store;

import java.time.LocalDate;
import java.util.Optional;

/**
 * A checked file, ready to be stored.
 *
 * @param fromDate earliest NAV date to be inserted; empty if nothing is
 * @param toDate latest NAV date to be inserted; empty if nothing is
 * @param writes must run inside one transaction; throws, so that the load can be prepared again,
 *         if since then a key to insert has been stored or blocked, a key to skip for a zero has
 *         been blocked, a key to hold as conflicting has been stored, or the owner has corrected a
 *         price of the file
 */
public record NavLoad(LoadCounts counts, Optional<LocalDate> fromDate, Optional<LocalDate> toDate,
        Runnable writes) {
}
