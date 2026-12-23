package com.financeengine.engine.api;

public enum RunStatus {
    /** Has a step waiting or executing. */
    RUNNING,
    /** The last step succeeded. */
    SUCCEEDED,
    /** A step is dead. */
    FAILED
}
