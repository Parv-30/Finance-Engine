package com.financeengine.marketdata.internal.nav.workflow;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.Schedule;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepHandler;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.store.LoadCounts;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import com.financeengine.marketdata.internal.nav.store.NavLoad;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fetches and loads the latest NAVs, then a range of history. A fetch passes the stored file on to
 * its load. The latest NAVs come first, so a history failure does not hold them back.
 */
class NavCollectionWorkflow {

    static final Duration STEP_TIMEOUT = Duration.ofMinutes(3);

    private static final String NAME = "marketdata.nav-collection";
    private static final String EVENT = "marketdata.nav-updated";
    private static final String NOTHING = "{}";
    private static final Duration OFFLINE_DELAY = Duration.ofMinutes(5);
    private static final Duration MAX_BACKOFF = Duration.ofHours(2);
    private static final RetryPolicy FETCHING = new RetryPolicy(5, Duration.ofMinutes(5), 3, MAX_BACKOFF);
    private static final RetryPolicy LOADING = new RetryPolicy(3, Duration.ofMinutes(1), 3, MAX_BACKOFF);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final NavSource source;
    private final NavLoader loader;
    private final NavCoverage coverage;
    private final Clock clock;
    private final NavProperties properties;

    NavCollectionWorkflow(NavSource source, NavLoader loader, NavCoverage coverage, Clock clock,
            NavProperties properties) {
        this.source = source;
        this.loader = loader;
        this.coverage = coverage;
        this.clock = clock;
        this.properties = properties;
    }

    WorkflowDefinition definition() {
        List<StepDefinition> steps = List.of(
                step("fetch-latest", this::fetchLatest, FETCHING),
                step("load-latest", this::loadLatest, LOADING),
                step("fetch-history", this::fetchHistory, FETCHING),
                step("load-history", this::loadHistory, LOADING));
        Optional<Schedule> schedule = properties.scheduleEnabled()
                ? Optional.of(new Schedule(properties.zone(), source::isOnline))
                : Optional.empty();
        // Public data only, so AI may be used to repair it.
        return new WorkflowDefinition(NAME, 1, steps, schedule, true);
    }

    private static StepDefinition step(String name, StepHandler handler, RetryPolicy retry) {
        return new StepDefinition(name, handler, retry, STEP_TIMEOUT);
    }

    private StepResult fetchLatest(StepContext context) throws Exception {
        NavFile file = download(source::fetchLatest);
        return passOn(Fetched.of(file, null, null));
    }

    private StepResult fetchHistory(StepContext context) throws Exception {
        if (!properties.historyEnabled()) {
            return new StepResult(NOTHING, List.of(), () -> { });
        }
        LocalDate today = LocalDate.ofInstant(clock.instant(), properties.zone());
        // Starts a few days back, for NAVs published late.
        LocalDate overlapStart = coverage.coveredThrough().orElse(today).minusDays(properties.overlapDays());
        LocalDate from = earlier(overlapStart, today);
        LocalDate to = earlier(from.plusDays(properties.maxRangeDays() - 1L), today);
        NavFile file = download(() -> source.fetchHistory(from, to));
        return passOn(Fetched.of(file, from, to));
    }

    private StepResult loadLatest(StepContext context) throws Exception {
        return load(NavLayout.LATEST, fetched(context), () -> { });
    }

    private StepResult loadHistory(StepContext context) throws Exception {
        // Nothing was fetched if history was off at the time.
        if (!properties.historyEnabled() || NOTHING.equals(context.inputJson())) {
            return new StepResult(JSON.writeValueAsString(new LoadCounts(0, 0, 0)), List.of(), () -> { });
        }
        Fetched fetched = fetched(context);
        return load(NavLayout.HISTORY, fetched, () -> coverage.advance(fetched.rangeStart(), fetched.coversThrough()));
    }

    private StepResult load(NavLayout layout, Fetched fetched, Runnable alsoWrite) throws IOException {
        NavFile file = fetched.file();
        NavLoad load = loader.prepare(file, source.read(layout, file.path()));
        Runnable writes = () -> {
            load.writes().run();
            alsoWrite.run();
        };
        return new StepResult(JSON.writeValueAsString(load.counts()), events(layout, file, load), writes);
    }

    private static List<NewEvent> events(NavLayout layout, NavFile file, NavLoad load) {
        if (load.counts().inserted() == 0) {
            return List.of();
        }
        var updated = new NavUpdated(layout, file.sha256(), load.fromDate().orElseThrow(),
                load.toDate().orElseThrow(), load.counts().inserted(), load.counts().held());
        return List.of(new NewEvent(EVENT, 1, file.sha256(), JSON.writeValueAsString(updated)));
    }

    // A failure while the source cannot even be reached is not the step's: it waits.
    private NavFile download(Download download) throws IOException, InterruptedException {
        try {
            return download.run();
        } catch (IOException e) {
            if (source.isOnline()) {
                throw e;
            }
            throw new StepDeferredException("The NAV source is unreachable", OFFLINE_DELAY);
        }
    }

    private static StepResult passOn(Fetched fetched) {
        return new StepResult(JSON.writeValueAsString(fetched), List.of(), () -> { });
    }

    private static Fetched fetched(StepContext context) {
        return JSON.readValue(context.inputJson(), Fetched.class);
    }

    private static LocalDate earlier(LocalDate one, LocalDate other) {
        return one.isBefore(other) ? one : other;
    }

    @FunctionalInterface
    private interface Download {
        NavFile run() throws IOException, InterruptedException;
    }

    /**
     * What a fetch step hands to its load step.
     *
     * @param coversFrom the first date of a history range; null for the latest file
     * @param coversThrough the last date of a history range; null for the latest file
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record Fetched(String sha256, String url, String path, long sizeBytes, Instant fetchedAt,
            LocalDate coversFrom, LocalDate coversThrough) {

        static Fetched of(NavFile file, LocalDate coversFrom, LocalDate coversThrough) {
            return new Fetched(file.sha256(), file.url(), file.path(), file.sizeBytes(), file.fetchedAt(),
                    coversFrom, coversThrough);
        }

        // A history fetch stored by an earlier version has no start; only its last date is certain.
        LocalDate rangeStart() {
            return coversFrom == null ? coversThrough : coversFrom;
        }

        NavFile file() {
            return new NavFile(sha256, url, path, sizeBytes, fetchedAt);
        }
    }

    /** The payload of {@code marketdata.nav-updated}, version 1. */
    private record NavUpdated(NavLayout source, String fileSha256, LocalDate fromDate, LocalDate toDate,
            int inserted, int held) {
    }
}
