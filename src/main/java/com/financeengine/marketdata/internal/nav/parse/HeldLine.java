package com.financeengine.marketdata.internal.nav.parse;

import java.time.LocalDate;

/**
 * A data row that is to be held for review.
 *
 * @param schemeCode with {@code date}, the fund and date the row leaves without a price; both are
 *         null if the line does not say both, or if the row costs no price
 */
public record HeldLine(int lineNumber, String rawLine, HoldReason reason, Integer schemeCode, LocalDate date) {
}
