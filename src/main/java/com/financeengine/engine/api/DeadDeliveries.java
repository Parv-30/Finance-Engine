package com.financeengine.engine.api;

import java.util.List;
import java.util.UUID;

/** Reading and retrying the deliveries the relay has given up on. */
public interface DeadDeliveries {

    /** Last failed first. */
    List<DeadDelivery> dead(int limit);

    /**
     * Makes the delivery due again, with all its attempts.
     *
     * @throws DeadDeliveryNotFoundException if this consumer has no dead delivery of this event
     */
    void retry(UUID eventId, String consumer);
}
