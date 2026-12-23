package com.financeengine.marketdata.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Long jobs, each a chain of short workflow runs. A failed run stops its job until it is retried. */
public interface NavJobs {

    int MAX_LISTED = 50;

    /**
     * @return the new job's ID
     * @throws NavJobNotAllowedException if a job is unfinished, or the kind cannot be started this
     *         way, as a backfill cannot
     */
    UUID start(NavJobKind kind);

    /**
     * Starts loading past NAVs of the followed funds. It ends by starting a reload.
     *
     * @param targetFrom the date to go back to
     * @return the new job's ID
     * @throws NavJobNotAllowedException if a job is unfinished, backfill is switched off, or no NAV
     *         history has been collected yet
     */
    UUID startBackfill(LocalDate targetFrom);

    /**
     * Starts loading five years and 14 days of past NAVs of the followed and Direct Growth funds, the
     * files an earlier backfill stored included. It ends by starting a reload.
     *
     * @return the new job's ID
     * @throws NavJobNotAllowedException as {@link #startBackfill} does
     */
    UUID startDirectGrowthBackfill();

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
