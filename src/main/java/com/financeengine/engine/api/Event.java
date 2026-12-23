package com.financeengine.engine.api;

import java.time.Instant;
import java.util.UUID;

/** A published event, as a consumer receives it. */
public record Event(UUID id, String type, int version, String aggregateId, String payloadJson,
        String traceId, Instant occurredAt) {
}
