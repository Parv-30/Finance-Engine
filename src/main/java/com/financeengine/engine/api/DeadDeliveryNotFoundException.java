package com.financeengine.engine.api;

import java.util.UUID;

public class DeadDeliveryNotFoundException extends RuntimeException {

    public DeadDeliveryNotFoundException(UUID eventId, String consumer) {
        super("Consumer " + consumer + " has no dead delivery of event " + eventId);
    }
}
