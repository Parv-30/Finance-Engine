package com.financeengine.engine.api;

/** A {@code PROPOSED} repair waits for the owner; {@code RETRIED} changed nothing but ran again. */
public enum RepairStatus {
    PROPOSED, APPLIED, REJECTED, NOT_REPAIRABLE, RETRIED
}
