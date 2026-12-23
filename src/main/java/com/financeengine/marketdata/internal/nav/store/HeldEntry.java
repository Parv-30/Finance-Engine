package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.marketdata.api.Resolution;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import java.time.Instant;

/**
 * A row of nav_held as the owner's review needs it.
 *
 * @param resolution null while the row is open
 * @param layout of the file the line came from
 */
record HeldEntry(long id, String reason, String fileSha256, int lineNumber, String rawLine, Instant heldAt,
        Resolution resolution, NavLayout layout) {
}
