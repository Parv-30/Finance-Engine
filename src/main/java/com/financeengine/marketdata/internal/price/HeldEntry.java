package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.Resolution;
import java.time.Instant;

/**
 * A row of price_held.
 *
 * @param price what accepting the row would store; null if the line has no usable price
 * @param resolution null while the row is open
 */
record HeldEntry(long id, String reason, String fileSha256, String fileName, int lineNumber, String rawLine,
        Instant heldAt, Resolution resolution, PriceRow price) {

    boolean isAcceptable() {
        return resolution != Resolution.ACCEPTED && price != null;
    }
}
