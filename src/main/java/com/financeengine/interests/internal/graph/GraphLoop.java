package com.financeengine.interests.internal.graph;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.context.SmartLifecycle;

/** Runs the sync at startup and every 5 seconds. Does nothing while the graph is off. */
class GraphLoop implements SmartLifecycle {

    private static final int EVERY_SECONDS = 5;

    private final SuggestionGraph graph;
    private ScheduledExecutorService executor;

    GraphLoop(SuggestionGraph graph) {
        this.graph = graph;
    }

    @Override
    public synchronized void start() {
        if (graph instanceof GraphSync sync && executor == null) {
            executor = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("graph-sync").factory());
            executor.scheduleWithFixedDelay(sync::tick, 0, EVERY_SECONDS, TimeUnit.SECONDS);
        }
    }

    @Override
    public synchronized void stop() {
        if (executor == null) {
            return;
        }
        executor.shutdown();
        try {
            // A rewrite cut off here rolls back and is redone at the next start.
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        executor = null;
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }
}
