package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.store.LoadCounts;
import com.financeengine.marketdata.internal.nav.store.NavLoad;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.marketdata.internal.nav.store.NavUpdated;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Each run loads one stored file again, oldest first, with the usual checks. Coverage is not moved.
 * The last run extends the history of the funds followed when the job began.
 */
class NavReloadWorkflow {

    static final String NAME = "marketdata.nav-reload";
    static final String ADVANCED = "marketdata.nav-job-advanced";

    private static final String FINISHED = "marketdata.nav-job-finished";
    private static final Duration STEP_TIMEOUT = Duration.ofMinutes(3);
    private static final RetryPolicy LOADING = new RetryPolicy(3, Duration.ofMinutes(1), 3, Duration.ofHours(2));
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NavSource source;
    private final NavLoader loader;
    private final JobTables tables;

    NavReloadWorkflow(NavSource source, NavLoader loader, JobTables tables) {
        this.source = source;
        this.loader = loader;
        this.tables = tables;
    }

    WorkflowDefinition definition() {
        var step = new StepDefinition("reload-file", this::reload, LOADING, STEP_TIMEOUT);
        // A job shows what the owner holds, so AI may not be used to repair it.
        return new WorkflowDefinition(NAME, 1, List.of(step), Optional.empty(), false);
    }

    private StepResult reload(StepContext context) throws IOException {
        JobStep at = JSON.readValue(context.inputJson(), JobStep.class);
        Optional<NavJob> job = tables.job(at.jobId()).filter(found -> isAt(found, at));
        // Cancelled, or an old run retried: there is nothing left to do.
        if (job.isEmpty()) {
            return new StepResult("{}", List.of(), () -> { });
        }
        var createdAt = job.get().createdAt();
        boolean last = at.sequence() >= tables.fileCount(createdAt);
        Optional<JobTables.StoredFile> stored = tables.file(createdAt, at.sequence());
        List<NewEvent> events = new ArrayList<>();
        LoadCounts counts = new LoadCounts(0, 0, 0);
        Runnable load = () -> { };
        if (stored.isPresent()) {
            var file = stored.get().file();
            var layout = stored.get().layout();
            NavLoad prepared = loader.prepare(file, source.read(layout, file.path()));
            events.addAll(NavUpdated.events(layout, file, prepared));
            counts = prepared.counts();
            load = prepared.writes();
        }
        events.add(last ? finished(at) : advanced(at));
        return new StepResult(JSON.writeValueAsString(counts), events, writes(at, last, load));
    }

    private Runnable writes(JobStep at, boolean last, Runnable load) {
        return () -> {
            // Locked first, so that a cancel cannot come between this and the commit.
            if (tables.lock(at.jobId()).filter(job -> isAt(job, at)).isEmpty()) {
                throw new IllegalStateException("The job was cancelled; nothing is applied");
            }
            load.run();
            if (last) {
                tables.extendHistory(at.jobId());
                tables.setStatus(at.jobId(), NavJobStatus.FINISHED);
            } else {
                tables.advanceTo(at.jobId(), at.sequence() + 1);
            }
        };
    }

    static boolean isAt(NavJob job, JobStep step) {
        return job.status() == NavJobStatus.RUNNING && job.sequence() == step.sequence();
    }

    private static NewEvent advanced(JobStep at) {
        var next = new JobStep(at.jobId(), at.sequence() + 1);
        return new NewEvent(ADVANCED, 1, at.jobId().toString(), JSON.writeValueAsString(next));
    }

    private static NewEvent finished(JobStep at) {
        var payload = new Finished(at.jobId().toString(), NavJobKind.RELOAD);
        return new NewEvent(FINISHED, 1, at.jobId().toString(), JSON.writeValueAsString(payload));
    }

    /** The payload of {@code marketdata.nav-job-finished}, version 1. */
    private record Finished(String jobId, NavJobKind kind) {
    }
}
