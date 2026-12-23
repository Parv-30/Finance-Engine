package com.financeengine.web.internal.events;

import com.financeengine.engine.api.DeadDelivery;
import java.time.Instant;
import java.util.UUID;

record DeadEventResponse(UUID eventId, String consumer, String eventType, int eventVersion,
        int attempts, String lastError, String traceId, Instant occurredAt, Instant failedAt) {

    static DeadEventResponse of(DeadDelivery delivery) {
        return new DeadEventResponse(delivery.eventId(), delivery.consumer(), delivery.eventType(),
                delivery.eventVersion(), delivery.attempts(), delivery.lastError(), delivery.traceId(),
                delivery.occurredAt(), delivery.failedAt());
    }
}
