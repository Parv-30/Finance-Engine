package com.financeengine.engine.internal.run;

import java.util.HashSet;
import java.util.Set;

/** Tells the workers to stop waiting for their handlers. Once given, it stays given. */
public final class ShutdownSignal {

    /** Ends the watching. */
    interface Watch extends AutoCloseable {
        @Override
        void close();
    }

    private final Set<Runnable> watchers = new HashSet<>();
    private boolean given;

    public synchronized void abandonRunning() {
        given = true;
        watchers.forEach(Runnable::run);
    }

    /** Runs the action when the signal is given, or now if it already has been. */
    synchronized Watch watch(Runnable action) {
        if (given) {
            action.run();
        } else {
            watchers.add(action);
        }
        return () -> forget(action);
    }

    private synchronized void forget(Runnable action) {
        watchers.remove(action);
    }
}
