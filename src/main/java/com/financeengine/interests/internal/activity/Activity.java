package com.financeengine.interests.internal.activity;

import com.financeengine.interests.api.ItemRef;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One row of the log.
 *
 * @param item null for a hint
 * @param topic only for a hint
 * @param sourceEventId only for a shortlisted company
 */
public record Activity(Kind kind, ItemRef item, String topic, Instant at, LocalDate day, UUID sourceEventId) {

    /** As stored; those of {@code ActivityKind} keep their names. */
    public enum Kind {
        HINT,
        OPENED,
        SAVED,
        UNSAVED,
        DISMISSED,
        UNDISMISSED,
        SHORTLISTED
    }

    public static Activity hint(String topic, Instant at, LocalDate day) {
        return new Activity(Kind.HINT, null, topic, at, day, null);
    }

    public static Activity of(Kind kind, ItemRef item, Instant at, LocalDate day) {
        return new Activity(kind, item, null, at, day, null);
    }

    public static Activity shortlisted(ItemRef item, Instant at, LocalDate day, UUID sourceEventId) {
        return new Activity(Kind.SHORTLISTED, item, null, at, day, sourceEventId);
    }
}
