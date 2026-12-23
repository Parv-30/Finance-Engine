package com.financeengine.research.api;

import java.time.Instant;
import java.util.UUID;

/** A screen as it came out when saved. It never changes. */
public record SavedShortlist(UUID id, String name, Instant createdAt, ScreenResult result) {
}
