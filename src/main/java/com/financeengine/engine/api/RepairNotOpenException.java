package com.financeengine.engine.api;

import java.util.UUID;

/** Only a proposed repair can be approved or rejected. */
public class RepairNotOpenException extends RuntimeException {

    public RepairNotOpenException(UUID repairId) {
        super("Repair " + repairId + " is not waiting for a decision");
    }
}
