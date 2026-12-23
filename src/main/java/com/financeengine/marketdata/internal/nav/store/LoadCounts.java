package com.financeengine.marketdata.internal.nav.store;

/**
 * What one load does with a file's rows. A row whose value is already stored is in none of these,
 * nor is one whose value the owner turned down.
 *
 * @param held rows held for review, including any that an earlier load already held
 */
public record LoadCounts(int inserted, int held, int skippedZero) {
}
