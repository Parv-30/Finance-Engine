package com.financeengine.marketdata.api;

import java.time.Instant;

/** A row held for review, with the file and line it came from. */
public record HeldNav(String reason, String fileSha256, int lineNumber, String rawLine, Instant heldAt) {
}
