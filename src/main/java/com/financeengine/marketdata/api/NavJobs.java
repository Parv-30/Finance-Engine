package com.financeengine.marketdata.api;

import java.util.List;
import java.util.UUID;

/** Long jobs, each a chain of short workflow runs. A failed run stops its job until it is retried. */
public interface NavJobs {

    int MAX_LISTED = 50;

    /**
     * @return the new job's ID
     * @throws NavJobNotAllowedException if a job of this kind is unfinished, or the kind cannot be
     *         started
     */
    UUID start(NavJobKind kind);

    /** Newest first, at most {@value #MAX_LISTED}. */
    List<NavJob> jobs();

    /**
     * Stops the chain of an unfinished job.
     *
     * @throws NavJobNotFoundException if there is no such job
     * @throws NavJobNotAllowedException if it is already finished or cancelled
     */
    void cancel(UUID id);
}
