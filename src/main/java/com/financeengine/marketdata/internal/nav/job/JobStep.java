package com.financeengine.marketdata.internal.nav.job;

import java.util.UUID;

/**
 * One run of a job: the run's input, and the payload of {@code marketdata.nav-job-advanced},
 * version 1.
 */
record JobStep(UUID jobId, int sequence) {

    String runKey() {
        return "job-" + jobId + "-" + sequence;
    }
}
