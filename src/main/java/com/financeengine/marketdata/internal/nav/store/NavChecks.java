package com.financeengine.marketdata.internal.nav.store;

import java.math.BigDecimal;

/**
 * The limits that reject a whole file.
 *
 * @param minLatestRows fewest data rows in a latest file; a history file needs one
 * @param maxHeldPercent a larger share of held data rows rejects the file
 * @param maxJumpPercent and {@code jumpMaxGapDays}: which single prices are held as jumps
 */
public record NavChecks(int minLatestRows, BigDecimal maxHeldPercent, BigDecimal maxJumpPercent,
        int jumpMaxGapDays) {

    /** With the default jump limit. */
    public NavChecks(int minLatestRows, BigDecimal maxHeldPercent) {
        this(minLatestRows, maxHeldPercent, BigDecimal.valueOf(25), 30);
    }
}
