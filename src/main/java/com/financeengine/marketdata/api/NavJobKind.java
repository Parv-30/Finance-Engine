package com.financeengine.marketdata.api;

public enum NavJobKind {
    /** Loads the stored files again. */
    RELOAD,
    /** Loads past NAVs of the followed funds. */
    BACKFILL
}
