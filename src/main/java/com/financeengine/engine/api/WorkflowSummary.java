package com.financeengine.engine.api;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

public record WorkflowSummary(String name, int version, Optional<ZoneId> dailyZone,
        Optional<LocalDate> lastScheduledDate) {
}
