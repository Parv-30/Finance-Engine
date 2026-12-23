package com.financeengine.marketdata.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A job and how far it is.
 *
 * @param sequence the number of the run it is at, or ended with, counted from 1
 * @param targetFrom how far back a backfill goes; null for a reload
 * @param cursor where a backfill has got to; null for a reload
 */
public record NavJob(UUID id, NavJobKind kind, NavJobStatus status, int sequence, LocalDate targetFrom,
        LocalDate cursor, Instant createdAt) {
}
