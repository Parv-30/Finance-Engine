package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavJob;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

record NavJobResponse(UUID jobId, String kind, String status, int sequence, LocalDate targetFrom,
        LocalDate cursor, Instant createdAt) {

    static NavJobResponse of(NavJob job) {
        return new NavJobResponse(job.id(), job.kind().name(), job.status().name(), job.sequence(),
                job.targetFrom(), job.cursor(), job.createdAt());
    }
}
