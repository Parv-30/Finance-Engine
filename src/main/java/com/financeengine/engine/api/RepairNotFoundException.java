package com.financeengine.engine.api;

import java.util.UUID;

public class RepairNotFoundException extends RuntimeException {

    public RepairNotFoundException(UUID repairId) {
        super("No repair has the id " + repairId);
    }
}
