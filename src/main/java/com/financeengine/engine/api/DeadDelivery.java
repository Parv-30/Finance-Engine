package com.financeengine.engine.api;

import java.time.Instant;
import java.util.UUID;

/**
 * A delivery the relay has given up on. It holds nothing of the event's payload, and of the failure
 * only the exception type, as both may hold private values.
 */
public record DeadDelivery(UUID eventId, String consumer, String eventType, int eventVersion,
        int attempts, String lastError, String traceId, Instant occurredAt, Instant failedAt) {
}
