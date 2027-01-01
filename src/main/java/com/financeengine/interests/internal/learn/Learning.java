package com.financeengine.interests.internal.learn;

import com.financeengine.engine.api.NewEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** What the parts of this package share. */
final class Learning {

    /** Says only that something changed: outbox rows are never deleted. */
    static final NewEvent CHANGED = new NewEvent("interests.changed", 1, "owner", "{}");

    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private Learning() {
    }

    /** The owner's day, for opening at most once a day and for age. */
    static LocalDate day(Instant at) {
        return LocalDate.ofInstant(at, ZONE);
    }
}
