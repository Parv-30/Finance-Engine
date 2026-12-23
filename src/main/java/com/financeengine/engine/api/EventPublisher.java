package com.financeengine.engine.api;

/** Publishes an event for a change made outside a step; a step returns its events in its result. */
public interface EventPublisher {

    /** Writes to the outbox inside the caller's transaction; fails if there is none. */
    void publish(NewEvent event);
}
