package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.marketdata.api.NavJobKind;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** The events of a job, each version 1. */
final class JobEvents {

    static final String ADVANCED = "marketdata.nav-job-advanced";

    private static final String FINISHED = "marketdata.nav-job-finished";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private JobEvents() {
    }

    /** The job's next run is to start. */
    static NewEvent advanced(JobStep next) {
        return new NewEvent(ADVANCED, 1, next.jobId().toString(), JSON.writeValueAsString(next));
    }

    static NewEvent finished(UUID job, NavJobKind kind) {
        var payload = new Finished(job.toString(), kind);
        return new NewEvent(FINISHED, 1, job.toString(), JSON.writeValueAsString(payload));
    }

    /** The payload of {@code marketdata.nav-job-finished}. */
    private record Finished(String jobId, NavJobKind kind) {
    }
}
