package com.financeengine.ai.internal;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/** Stands in for the table, so that the rules can be tested without a database. */
final class InMemoryCallStore implements CallStore {

    record Row(NewCall call, CallResult result) {
    }

    final List<Row> rows = new ArrayList<>();

    private final Set<UUID> discarded = new HashSet<>();

    @Override
    public synchronized void discard(String requestHash, Instant at) {
        rows.stream()
                .filter(row -> row.call().requestHash().equals(requestHash))
                .filter(row -> row.result() != null && row.result().outcome() == Outcome.OK)
                .forEach(row -> discarded.add(row.call().id()));
    }

    @Override
    public synchronized Optional<String> reply(String requestHash) {
        return rows.stream()
                .filter(row -> row.call().requestHash().equals(requestHash))
                .filter(row -> row.result() != null && row.result().outcome() == Outcome.OK)
                .filter(row -> !discarded.contains(row.call().id()))
                .map(row -> row.result().reply())
                .reduce((first, second) -> second);
    }

    @Override
    public synchronized Optional<Duration> admit(NewCall call, Function<Usage, Optional<Duration>> refusal) {
        Optional<Duration> refused = refusal.apply(usage(call.at()));
        if (refused.isEmpty()) {
            rows.add(new Row(call, null));
        }
        return refused;
    }

    @Override
    public synchronized void finish(UUID id, CallResult result) {
        rows.replaceAll(row -> row.call().id().equals(id) ? new Row(row.call(), result) : row);
        if (result.discardedAt() != null) {
            discarded.add(id);
        }
    }

    @Override
    public synchronized Usage usage(Instant now) {
        Instant dayStart = now.atZone(ZoneOffset.UTC).truncatedTo(ChronoUnit.DAYS).toInstant();
        int today = (int) rows.stream().filter(row -> !row.call().at().isBefore(dayStart)).count();
        List<Instant> lastMinute = rows.stream()
                .map(row -> row.call().at())
                .filter(at -> at.isAfter(now.minusSeconds(60)))
                .sorted()
                .toList();
        List<Finished> latest = rows.stream()
                .filter(row -> row.result() != null && row.result().outcome() != Outcome.RATE_LIMITED)
                .sorted(Comparator.comparing((Row row) -> row.result().finishedAt()).reversed())
                .limit(Limits.FAILURES_BEFORE_PAUSE)
                .map(row -> new Finished(row.result().outcome(), row.result().finishedAt()))
                .toList();
        Instant retryAt = rows.stream()
                .filter(row -> row.result() != null && row.result().retryAt() != null)
                .map(row -> row.result().retryAt())
                .filter(at -> at.isAfter(now))
                .max(Comparator.naturalOrder())
                .orElse(null);
        return new Usage(today, lastMinute, latest, retryAt);
    }
}
