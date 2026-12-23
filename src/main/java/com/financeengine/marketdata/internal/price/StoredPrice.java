package com.financeengine.marketdata.internal.price;

import java.math.BigDecimal;
import java.time.Instant;

/** A stored close and the line it came from. */
record StoredPrice(BigDecimal close, String fileSha256, int lineNumber, Instant recordedAt) {
}
