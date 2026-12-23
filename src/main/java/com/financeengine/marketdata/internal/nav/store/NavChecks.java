package com.financeengine.marketdata.internal.nav.store;

import java.math.BigDecimal;

/**
 * The limits that reject a whole file.
 *
 * @param minLatestRows fewest data rows in a latest file; a history file needs one
 * @param maxHeldPercent a larger share of held data rows rejects the file
 */
public record NavChecks(int minLatestRows, BigDecimal maxHeldPercent) {
}
