package com.financeengine.engine.api;

public enum StepStatus {
    /** Claimable once it is due; also while waiting to retry. */
    READY,
    /** Leased to a worker. */
    RUNNING,
    SUCCEEDED,
    /** A permanent error, or attempts used up. */
    DEAD
}
