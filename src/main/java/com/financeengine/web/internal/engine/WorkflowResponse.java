package com.financeengine.web.internal.engine;

import com.financeengine.engine.api.WorkflowSummary;
import java.time.LocalDate;
import java.time.ZoneId;

/** @param dailyZone null, like the last scheduled date, if there is none */
record WorkflowResponse(String name, int version, String dailyZone, LocalDate lastScheduledDate) {

    static WorkflowResponse of(WorkflowSummary workflow) {
        return new WorkflowResponse(workflow.name(), workflow.version(),
                workflow.dailyZone().map(ZoneId::getId).orElse(null),
                workflow.lastScheduledDate().orElse(null));
    }
}
