package com.financeengine.marketdata.api;

import java.time.Instant;

/**
 * A held line of a price file and where the owner's decision on it stands.
 *
 * @param resolution null while the row is open
 * @param acceptable whether {@link PriceReview#accept} would be allowed now
 */
public record HeldPrice(long id, String reason, String fileSha256, String fileName, int lineNumber, String rawLine,
        Instant heldAt, Resolution resolution, boolean acceptable) {
}
