package com.financeengine.engine.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reading and retrying runs. */
public interface EngineRuns {

    List<WorkflowSummary> workflows();

    /** Newest first. */
    List<RunSummary> runs(RunQuery query);

    Optional<RunDetail> run(UUID runId);

    /**
     * @throws RunNotFoundException if there is no such run
     * @throws RunNotFailedException if the run has not failed
     */
    void retry(UUID runId);
}
