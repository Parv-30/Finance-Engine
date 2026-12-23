package com.financeengine.marketdata.api;

import java.time.Instant;

/**
 * A held row and where the owner's decision on it stands.
 *
 * @param resolution null while the row is open
 * @param acceptable whether {@link HeldReview#accept} would be allowed now
 */
public record HeldRow(long id, String reason, String fileSha256, int lineNumber, String rawLine, Instant heldAt,
        Resolution resolution, boolean acceptable) {
}
