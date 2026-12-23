package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobScope;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.internal.nav.fetch.HttpStatusException;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.store.LoadCounts;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import com.financeengine.marketdata.internal.nav.store.NavLoad;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.marketdata.internal.nav.store.NavUpdated;
import com.financeengine.marketdata.internal.nav.workflow.NavProperties;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/**
 * Each run fetches and loads one range of history before what the stored files cover, until they
 * reach the job's target. Only the funds in the job's scope are stored. The last run starts a reload,
 * which judges zeros with all prices present and only then extends the funds' history.
 */
class NavBackfillWorkflow {

    static final String NAME = "marketdata.nav-backfill";

    private static final Logger log = LoggerFactory.getLogger(NavBackfillWorkflow.class);

    private static final String NOTHING = "{}";
    private static final Duration STEP_TIMEOUT = Duration.ofMinutes(3);
    private static final Duration OFFLINE_DELAY = Duration.ofMinutes(5);
    private static final Duration MAX_BACKOFF = Duration.ofHours(2);
    private static final RetryPolicy FETCHING = new RetryPolicy(5, Duration.ofMinutes(5), 3, MAX_BACKOFF);
    private static final RetryPolicy LOADING = new RetryPolicy(3, Duration.ofMinutes(1), 3, MAX_BACKOFF);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NavSource source;
    private final NavLoader loader;
    private final JobTables tables;
    private final Clock clock;
    private final NavProperties properties;
    // By job, the status of a refusal. Kept here as well, in case it cannot be recorded on the job.
    private final Map<UUID, Integer> refusals = new ConcurrentHashMap<>();

    NavBackfillWorkflow(NavSource source, NavLoader loader, JobTables tables, Clock clock,
            NavProperties properties) {
        this.source = source;
        this.loader = loader;
        this.tables = tables;
        this.clock = clock;
        this.properties = properties;
    }

    WorkflowDefinition definition() {
        var steps = List.of(
                new StepDefinition("fetch-range", this::fetch, FETCHING, STEP_TIMEOUT),
                new StepDefinition("load-range", this::load, LOADING, STEP_TIMEOUT));
        // A job shows what the owner holds, so AI may not be used to repair it.
        return new WorkflowDefinition(NAME, 1, steps, Optional.empty(), false);
    }

    private StepResult fetch(StepContext context) throws Exception {
        JobStep at = JSON.readValue(context.inputJson(), JobStep.class);
        Optional<NavJob> job = unfinished(at);
        if (job.isEmpty()) {
            return nothing();
        }
        Integer refused = refusals.get(at.jobId());
        if (refused != null) {
            throw stop(at.jobId(), refused, null);
        }
        if (!properties.backfillEnabled()) {
            throw new PermanentStepException("Backfill is switched off");
        }
        JobTables.Coverage coverage = tables.coverage()
                .orElseThrow(() -> new PermanentStepException("No NAV history has been collected"));
        LocalDate target = job.get().targetFrom();
        if (!coverage.filesFrom().isAfter(target)) {
            return passOn(new Fetched(at.jobId(), at.sequence(), null, null, null, 0, null, null));
        }
        // Always a whole range, reaching into what is covered if need be: a few days at the end,
        // if all were holidays, would give a file without rows.
        LocalDate from = later(target, coverage.filesFrom().minusDays(properties.maxRangeDays()));
        LocalDate to = earlier(from.plusDays(properties.maxRangeDays() - 1L), coverage.coveredThrough());
        NavFile file = request(at, from, to);
        return passOn(new Fetched(at.jobId(), at.sequence(), file.sha256(), file.url(), file.path(),
                file.sizeBytes(), file.fetchedAt(), from));
    }

    private NavFile request(JobStep at, LocalDate from, LocalDate to) throws IOException, InterruptedException {
        Instant now = clock.instant();
        // Recorded before the request, so that a restart after a kill still waits.
        if (!tables.claimRequest(at, now, properties.backfillGap())) {
            Duration wait = Duration.between(now, tables.lastRequest().orElse(now).plus(properties.backfillGap()));
            throw new StepDeferredException("Waiting between requests to the publisher", wait);
        }
        try {
            return source.fetchPastRange(from, to);
        } catch (HttpStatusException e) {
            if (isRefusal(e.status())) {
                throw stop(at.jobId(), e.status(), e);
            }
            throw e;
        } catch (IOException e) {
            if (source.isHistoryOnline()) {
                throw e;
            }
            throw new StepDeferredException("The NAV history source is unreachable", OFFLINE_DELAY);
        } finally {
            recordRequestEnd(at.jobId());
        }
    }

    // Ends the job, so that neither a retried run nor a restart asks a refusing publisher again.
    private PermanentStepException stop(UUID job, int status, HttpStatusException cause) {
        refusals.put(job, status);
        try {
            tables.setStatus(job, NavJobStatus.CANCELLED);
        } catch (RuntimeException e) {
            log.error("Could not cancel refused job {}: {}", job, e.getClass().getName());
        }
        return new PermanentStepException("The publisher refused the request with status " + status
                + "; the backfill is cancelled", cause);
    }

    // It must not hide what the request ended with. The gap then counts from the request's start.
    private void recordRequestEnd(UUID job) {
        try {
            tables.requestEnded(job, clock.instant());
        } catch (RuntimeException e) {
            log.warn("Could not record the end of a request of job {}: {}", job, e.getClass().getName());
        }
    }

    // Asking again would not help, and may make matters worse.
    private static boolean isRefusal(int status) {
        return status >= 300 && status < 500 || status == 503;
    }

    private StepResult load(StepContext context) throws Exception {
        if (NOTHING.equals(context.inputJson())) {
            return nothing();
        }
        Fetched fetched = JSON.readValue(context.inputJson(), Fetched.class);
        var at = new JobStep(fetched.jobId(), fetched.sequence());
        Optional<NavJob> job = unfinished(at);
        if (job.isEmpty()) {
            return nothing();
        }
        List<NewEvent> events = new ArrayList<>();
        LoadCounts counts = new LoadCounts(0, 0, 0);
        Runnable load = () -> { };
        boolean last = true;
        if (fetched.sha256() != null) {
            var file = new NavFile(fetched.sha256(), fetched.url(), fetched.path(), fetched.sizeBytes(),
                    fetched.fetchedAt());
            NavLoad prepared = prepare(at.jobId(), file);
            events.addAll(NavUpdated.events(NavLayout.HISTORY, file, prepared));
            counts = prepared.counts();
            load = () -> {
                prepared.writes().run();
                tables.reached(at.jobId(), fetched.from());
            };
            last = !fetched.from().isAfter(job.get().targetFrom());
        }
        Runnable then;
        if (last) {
            var reload = new JobStep(UUID.randomUUID(), 1);
            events.add(JobEvents.finished(at.jobId(), NavJobKind.BACKFILL));
            events.add(JobEvents.advanced(reload));
            then = () -> finishAndAddReload(at.jobId(), reload.jobId());
        } else {
            events.add(JobEvents.advanced(new JobStep(at.jobId(), at.sequence() + 1)));
            then = () -> tables.advanceTo(at.jobId(), at.sequence() + 1);
        }
        return new StepResult(JSON.writeValueAsString(counts), events, writes(at, load, then));
    }

    private NavLoad prepare(UUID job, NavFile file) throws IOException {
        ParsedNavFile parsed = source.read(NavLayout.HISTORY, file.path());
        return tables.scope(job) == NavJobScope.DIRECT_GROWTH
                ? loader.prepareFollowedAndDirectGrowth(file, parsed)
                : loader.prepareFollowedOnly(file, parsed);
    }

    private Runnable writes(JobStep at, Runnable load, Runnable then) {
        return () -> {
            // Locked first, so that a cancel cannot come between this and the commit.
            if (tables.lock(at.jobId()).filter(job -> NavReloadWorkflow.isAt(job, at)).isEmpty()) {
                throw new IllegalStateException("The job was cancelled; nothing is applied");
            }
            load.run();
            then.run();
        };
    }

    // The reload's first run is started by the event, like each later one.
    private void finishAndAddReload(UUID backfill, UUID reload) {
        tables.setStatus(backfill, NavJobStatus.FINISHED);
        if (!tables.add(reload, NavJobKind.RELOAD, clock.instant())) {
            throw new IllegalStateException("A reload is unfinished");
        }
    }

    private Optional<NavJob> unfinished(JobStep at) {
        return tables.job(at.jobId()).filter(job -> NavReloadWorkflow.isAt(job, at));
    }

    private static StepResult nothing() {
        return new StepResult(NOTHING, List.of(), () -> { });
    }

    private static StepResult passOn(Fetched fetched) {
        return new StepResult(JSON.writeValueAsString(fetched), List.of(), () -> { });
    }

    private static LocalDate earlier(LocalDate one, LocalDate other) {
        return one.isBefore(other) ? one : other;
    }

    private static LocalDate later(LocalDate one, LocalDate other) {
        return one.isAfter(other) ? one : other;
    }

    /**
     * What the fetch step hands to the load step. All but the job's are null or zero when there was
     * nothing left to fetch.
     *
     * @param from the first date of the range
     */
    private record Fetched(UUID jobId, int sequence, String sha256, String url, String path, long sizeBytes,
            Instant fetchedAt, LocalDate from) {
    }
}
