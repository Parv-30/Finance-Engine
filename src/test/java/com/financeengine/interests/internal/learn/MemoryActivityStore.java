package com.financeengine.interests.internal.learn;

import com.financeengine.interests.internal.activity.Activity;
import com.financeengine.interests.internal.activity.ActivityStore;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Keeps the two uniqueness rules of the tables. */
class MemoryActivityStore implements ActivityStore {

    final List<Activity> log = new ArrayList<>();
    final Map<String, BigDecimal> stored = new LinkedHashMap<>();
    Instant resetAt;
    long revision;

    @Override
    public Optional<Instant> lock() {
        return Optional.ofNullable(resetAt);
    }

    @Override
    public boolean add(Activity added) {
        boolean repeat = log.stream().anyMatch(old -> (added.sourceEventId() != null
                && added.sourceEventId().equals(old.sourceEventId()) && added.item().equals(old.item()))
                || (added.kind() == Activity.Kind.OPENED && old.kind() == added.kind()
                        && Objects.equals(old.item(), added.item()) && old.day().equals(added.day())));
        if (!repeat) {
            log.add(added);
        }
        return !repeat;
    }

    @Override
    public List<Activity> all() {
        return List.copyOf(log);
    }

    @Override
    public void removeHints() {
        log.removeIf(activity -> activity.kind() == Activity.Kind.HINT);
    }

    @Override
    public void replaceStrengths(Map<String, BigDecimal> strengths, Instant asOf) {
        stored.clear();
        stored.putAll(strengths);
    }

    @Override
    public void raiseRevision() {
        revision++;
    }

    @Override
    public void erase(Instant at) {
        log.clear();
        stored.clear();
        resetAt = at;
        revision++;
    }
}
