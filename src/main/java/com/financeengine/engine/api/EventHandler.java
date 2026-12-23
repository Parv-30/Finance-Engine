package com.financeengine.engine.api;

/** A consumer of one event type. Delivery order is not guaranteed. */
public interface EventHandler {

    String consumerName();

    String eventType();

    int eventVersion();

    void handle(Event event);
}
