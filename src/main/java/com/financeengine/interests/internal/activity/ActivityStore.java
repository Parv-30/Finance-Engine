package com.financeengine.interests.internal.activity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The activity log, the strengths learned from it and the state row. */
public interface ActivityStore {

    /**
     * Creates the state row if there is none and locks it until the transaction ends, so that
     * writers take turns: a reset cannot fall in the middle of another change.
     *
     * @return when everything was last erased
     */
    Optional<Instant> lock();

    /** @return false if it repeats a row: an open of the same day, or a company of the same event */
    boolean add(Activity activity);

    /** In the order written. */
    List<Activity> all();

    void removeHints();

    void replaceStrengths(Map<String, BigDecimal> strengths, Instant asOf);

    /** Only after {@link #lock}. */
    void raiseRevision();

    /** Erases the log and the strengths and raises the revision. Only after {@link #lock}. */
    void erase(Instant at);
}
