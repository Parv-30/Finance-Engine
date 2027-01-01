package com.financeengine.interests.internal.graph;

import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.GraphStatus;
import com.financeengine.interests.internal.suggest.TopicPath;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the graph equal to what PostgreSQL and the modules say, by rewriting it. It is read only while
 * it holds what was last synced for the current revision. Logs name only the type of a failure, as
 * its message may quote what was being written.
 */
class GraphSync implements SuggestionGraph, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(GraphSync.class);
    private static final Duration DRIFT_CHECK_EVERY = Duration.ofMinutes(10);
    private static final Duration WAIT_AFTER_FAILURE = Duration.ofSeconds(30);

    private record Synced(long revision, String hash, Instant at) {
    }

    private final GraphStore store;
    private final LongSupplier revision;
    private final Supplier<GraphContent> wanted;
    private final Clock clock;

    private final AtomicBoolean rebuildAsked = new AtomicBoolean();
    // The graph is to be read back: after a failure, or when it was found changed.
    private final AtomicBoolean suspect = new AtomicBoolean();
    private volatile Synced synced;
    private volatile Instant failedAt;
    private Instant checkedAt;

    GraphSync(GraphStore store, LongSupplier revision, Supplier<GraphContent> wanted, Clock clock) {
        this.store = store;
        this.revision = revision;
        this.wanted = wanted;
        this.clock = clock;
    }

    /** One turn of the sync loop. Never throws, so that the loop goes on. */
    synchronized void tick() {
        if (waiting()) {
            return;
        }
        try {
            sync();
        } catch (RuntimeException e) {
            LOG.warn("The graph could not be synced: {}", e.getClass().getSimpleName());
        }
    }

    private void sync() {
        Instant now = clock.instant();
        // Read before the content, so that a change made meanwhile is synced again.
        long current = revision.getAsLong();
        boolean due = checkedAt == null || !now.isBefore(checkedAt.plus(DRIFT_CHECK_EVERY));
        Synced last = synced;
        if (!due && !rebuildAsked.get() && !suspect.get() && last != null && last.revision() == current) {
            return;
        }
        GraphContent content = wanted.get();
        String hash = content.hash();
        boolean forced = rebuildAsked.getAndSet(false);
        boolean readBack = suspect.getAndSet(false) || due;
        try {
            Optional<String> held = readBack
                    ? Optional.of(GraphContent.hash(store.lines()))
                    : store.storedHash();
            // Reading back leaves out the sync state, which is checked on its own.
            if (forced || !held.equals(Optional.of(hash))
                    || readBack && !store.storedHash().equals(Optional.of(hash))) {
                store.replace(content, now);
                LOG.info("The graph was rewritten");
            }
        } catch (RuntimeException e) {
            rebuildAsked.compareAndSet(false, forced);
            failed(e);
            return;
        }
        failedAt = null;
        synced = new Synced(current, hash, now);
        if (readBack) {
            checkedAt = now;
        }
    }

    @Override
    public Optional<List<TopicPath>> paths(Set<String> interestedTopics) {
        Synced last = synced;
        try {
            if (waiting() || last == null || last.revision() != revision.getAsLong()) {
                return Optional.empty();
            }
            Optional<List<TopicPath>> paths = store.paths(last.hash(), interestedTopics);
            if (paths.isEmpty()) {
                suspect.set(true);
            }
            return paths;
        } catch (RuntimeException e) {
            failed(e);
            return Optional.empty();
        }
    }

    @Override
    public GraphStatus status() {
        Synced last = synced;
        return new GraphStatus(state(last), Optional.ofNullable(last).map(Synced::at));
    }

    private GraphState state(Synced last) {
        if (waiting()) {
            return GraphState.UNAVAILABLE;
        }
        try {
            Optional<String> held = store.storedHash();
            boolean current = last != null && held.equals(Optional.of(last.hash()))
                    && last.revision() == revision.getAsLong();
            if (last != null && !held.equals(Optional.of(last.hash()))) {
                suspect.set(true);
            }
            return current ? GraphState.IN_SYNC : GraphState.BEHIND;
        } catch (RuntimeException e) {
            failed(e);
            return GraphState.UNAVAILABLE;
        }
    }

    /** Done by the next turn of the loop, without waiting out an earlier failure. */
    @Override
    public void rebuild() {
        rebuildAsked.set(true);
        failedAt = null;
    }

    @Override
    public void close() {
        store.close();
    }

    private boolean waiting() {
        Instant failed = failedAt;
        return failed != null && clock.instant().isBefore(failed.plus(WAIT_AFTER_FAILURE));
    }

    private void failed(RuntimeException e) {
        if (failedAt == null) {
            LOG.warn("The graph is not available, paths are found without it: {}", e.getClass().getSimpleName());
        }
        failedAt = clock.instant();
        suspect.set(true);
    }
}
