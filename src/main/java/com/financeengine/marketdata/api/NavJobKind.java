package com.financeengine.marketdata.api;

public enum NavJobKind {
    /** Loads the stored files again. */
    RELOAD,
    /** Loads past NAVs of the funds in the job's scope. */
    BACKFILL
}
