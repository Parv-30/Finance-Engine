package com.financeengine.engine.api;

import java.util.List;
import java.util.UUID;

/** Reading and deciding repairs. */
public interface Repairs {

    /** Newest first. */
    List<Repair> repairs(int limit);

    /**
     * Applies the patch and retries the run.
     *
     * @throws RepairNotFoundException if there is no such repair
     * @throws RepairNotOpenException if the repair is not {@link RepairStatus#PROPOSED}
     */
    void approve(UUID id);

    /**
     * @throws RepairNotFoundException if there is no such repair
     * @throws RepairNotOpenException if the repair is not {@link RepairStatus#PROPOSED}
     */
    void reject(UUID id);
}
