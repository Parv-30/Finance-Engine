package com.financeengine.marketdata.internal.nav.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.PermanentStepException;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDeferredException;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobNotAllowedException;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.marketdata.internal.nav.workflow.NavProperties;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** A backfill one step at a time, with the default gap: no workers and no relay. */
@DatabaseTest
@DirtiesContext
class NavBackfillStepsIT {

    private static final BackfillPublisher PUBLISHER = new BackfillPublisher();
    private static final LocalDate TARGET = LocalDate.parse("2025-01-06");

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.history-url", PUBLISHER::historyUrl);
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
    }

    @AfterAll
    static void stopPublisher() {
        PUBLISHER.close();
    }

    @Autowired
    private NavJobs jobs;

    @Autowired
    private NavHistory history;

    @Autowired
    private List<WorkflowDefinition> workflows;

    @Autowired
    private NavProperties properties;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private PlatformTransactionManager transactions;

    @Autowired
    private Clock clock;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void seed() {
        PUBLISHER.reset();
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                + "values (1, '2025-03-31', '2025-03-20', '2025-03-20')").update();
        history.follow(1);
    }

    @Test
    void theDefaultGapIsTwoMinutesAndTheSwitchIsOn() {
        assertThat(properties.backfillGap()).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.backfillEnabled()).isTrue();
    }

    @Test
    void theFirstLoadStoresFollowedFundsOnlyAndLeavesHistoryFromAlone() throws Exception {
        UUID id = jobs.startBackfill(TARGET);

        StepResult loaded = load(id, 1, fetch(id, 1));
        apply(loaded);

        assertThat(PUBLISHER.requests()).containsExactly("2025-02-17..2025-03-19");
        assertThat(column("select distinct scheme_code from marketdata.nav")).containsExactly("1");
        assertThat(column("select followed_only::text from marketdata.nav_file")).containsExactly("true");
        assertThat(column("select concat_ws(' ', covered_through, full_from, files_from) "
                + "from marketdata.nav_coverage")).containsExactly("2025-03-31 2025-03-20 2025-02-17");
        assertThat(column("select coalesce(history_from::text, '-') from marketdata.followed_scheme"))
                .containsExactly("-");
        assertThat(jobs.jobs()).singleElement().satisfies(job -> {
            assertThat(job.targetFrom()).isEqualTo(TARGET);
            assertThat(job.cursor()).isEqualTo("2025-02-17");
            assertThat(job.sequence()).isEqualTo(2);
        });
        assertThat(loaded.events()).extracting(NewEvent::type)
                .containsExactly("marketdata.nav-updated", "marketdata.nav-job-advanced");
    }

    @Test
    void theNextRequestWaitsForTheGap() throws Exception {
        UUID id = jobs.startBackfill(TARGET);
        apply(load(id, 1, fetch(id, 1)));

        assertThatThrownBy(() -> fetch(id, 2))
                .isInstanceOfSatisfying(StepDeferredException.class, deferred -> assertThat(deferred.delay())
                        .isBetween(Duration.ofSeconds(100), Duration.ofMinutes(2)));
        assertThat(PUBLISHER.requests()).hasSize(1);
    }

    @Test
    void theGapAlsoHoldsAfterACancelAndANewJob() throws Exception {
        UUID first = jobs.startBackfill(TARGET);
        fetch(first, 1);
        jobs.cancel(first);
        UUID second = jobs.startBackfill(TARGET);

        assertThatThrownBy(() -> fetch(second, 1)).isInstanceOf(StepDeferredException.class);
        assertThat(PUBLISHER.requests()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 429, 451, 503})
    void aRefusalStopsTheChainAtOnce(int status) {
        PUBLISHER.answer(status);
        UUID id = jobs.startBackfill(TARGET);

        assertThatThrownBy(() -> fetch(id, 1))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("refused")
                .hasMessageContaining(Integer.toString(status));
        assertThat(PUBLISHER.requests()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 303, 307, 308})
    void aRedirectIsNotFollowedAndStopsTheBackfill(int status) {
        PUBLISHER.answer(status);
        UUID id = jobs.startBackfill(TARGET);

        assertThatThrownBy(() -> fetch(id, 1))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining(Integer.toString(status));
        assertThat(PUBLISHER.requests()).hasSize(1);
    }

    @Test
    void aRefusalEndsTheJobSoThatARetryAsksNothing() throws Exception {
        PUBLISHER.answer(403);
        UUID id = jobs.startBackfill(TARGET);
        assertThatThrownBy(() -> fetch(id, 1)).isInstanceOf(PermanentStepException.class);
        PUBLISHER.answer(200);

        assertThat(jobs.jobs()).extracting(NavJob::status).containsExactly(NavJobStatus.CANCELLED);
        assertThat(load(id, 1, fetch(id, 1)).events()).isEmpty();
        assertThat(PUBLISHER.requests()).hasSize(1);
    }

    @Test
    void afterARefusalAFailureToRecordTheRequestsEndHidesNothing() {
        PUBLISHER.answer(403);
        var workflow = backfill(properties, new JobTables(jdbc) {
            @Override
            void requestEnded(UUID id, Instant at) {
                throw new IllegalStateException("made-up database failure");
            }
        });
        UUID id = jobs.startBackfill(TARGET);

        assertThatThrownBy(() -> execute(workflow, 0, input(id, 1))).isInstanceOf(PermanentStepException.class);
        assertThat(jobs.jobs()).extracting(NavJob::status).containsExactly(NavJobStatus.CANCELLED);
    }

    @Test
    void aRefusalThatCannotBeRecordedIsStillNotAskedAgain() {
        PUBLISHER.answer(403);
        var workflow = backfill(properties, new JobTables(jdbc) {
            @Override
            void setStatus(UUID id, NavJobStatus status) {
                throw new IllegalStateException("made-up database failure");
            }
        });
        UUID id = jobs.startBackfill(TARGET);

        for (int attempt = 1; attempt <= 2; attempt++) {
            assertThatThrownBy(() -> execute(workflow, 0, input(id, 1)))
                    .isInstanceOf(PermanentStepException.class)
                    .hasMessageContaining("refused");
        }
        assertThat(PUBLISHER.requests()).hasSize(1);
    }

    // The latest NAVs' host, a closed port here, is not the one asked whether it is online.
    @Test
    void aServerFaultIsAFailureToRetryWhileTheHistoryHostIsOnline() {
        PUBLISHER.answer(500);
        UUID id = jobs.startBackfill(TARGET);

        assertThatThrownBy(() -> fetch(id, 1)).isInstanceOf(IOException.class);
    }

    @Test
    void anUnreachableHistoryHostDefersTheStep() {
        var workflow = backfill(withBackfill(true, URI.create("http://127.0.0.1:1/history")));
        UUID id = jobs.startBackfill(TARGET);

        assertThatThrownBy(() -> execute(workflow, 0, input(id, 1)))
                .isInstanceOf(StepDeferredException.class)
                .hasMessageContaining("unreachable");
    }

    @Test
    void switchedOffNoJobStartsAndARunningOneRequestsNothing() {
        NavProperties off = withBackfill(false, properties.historyUrl());
        var refusing = new JdbcNavJobs(new JobTables(jdbc), launcher, transactions, clock, off);

        assertThatThrownBy(() -> refusing.startBackfill(TARGET))
                .isInstanceOf(NavJobNotAllowedException.class)
                .hasMessageContaining("switched off");
        assertThat(jobs.jobs()).isEmpty();

        UUID id = jobs.startBackfill(TARGET);
        assertThatThrownBy(() -> execute(backfill(off), 0, input(id, 1)))
                .isInstanceOf(PermanentStepException.class)
                .hasMessageContaining("switched off");
        assertThat(PUBLISHER.requests()).isEmpty();
    }

    @Test
    void aCancelledJobRequestsAndStoresNothing() throws Exception {
        UUID id = jobs.startBackfill(TARGET);
        StepResult fetched = fetch(id, 1);
        StepResult loaded = load(id, 1, fetched);
        jobs.cancel(id);

        assertThatThrownBy(() -> apply(loaded)).isInstanceOf(IllegalStateException.class);
        assertThat(load(id, 1, fetched).events()).isEmpty();
        assertThat(load(id, 1, fetch(id, 1)).events()).isEmpty();
        assertThat(PUBLISHER.requests()).hasSize(1);
        assertThat(column("select count(*) from marketdata.nav")).containsExactly("0");
    }

    @Test
    void onlyOneJobIsUnfinishedAtATime() {
        UUID reload = jobs.start(NavJobKind.RELOAD);
        assertThatThrownBy(() -> jobs.startBackfill(TARGET)).isInstanceOf(NavJobNotAllowedException.class);
        jobs.cancel(reload);

        jobs.startBackfill(TARGET);
        assertThatThrownBy(() -> jobs.startBackfill(TARGET)).isInstanceOf(NavJobNotAllowedException.class);
        assertThatThrownBy(() -> jobs.start(NavJobKind.RELOAD)).isInstanceOf(NavJobNotAllowedException.class);
    }

    @Test
    void withoutCollectedHistoryThereIsNowhereToStartFrom() {
        jdbc.sql("delete from marketdata.nav_coverage").update();

        assertThatThrownBy(() -> jobs.startBackfill(TARGET))
                .isInstanceOf(NavJobNotAllowedException.class)
                .hasMessageContaining("daily collection");
    }

    @Test
    void theLastRangeStartsTheClosingReload() throws Exception {
        LocalDate target = LocalDate.parse("2025-03-10");
        UUID id = jobs.startBackfill(target);

        StepResult loaded = load(id, 1, fetch(id, 1));
        apply(loaded);

        // A whole range is asked for, so that a short remainder is never a file without rows.
        assertThat(PUBLISHER.requests()).containsExactly("2025-03-10..2025-03-31");
        assertThat(jobs.jobs()).extracting(NavJob::kind, NavJob::status).containsExactlyInAnyOrder(
                org.assertj.core.api.Assertions.tuple(NavJobKind.BACKFILL, NavJobStatus.FINISHED),
                org.assertj.core.api.Assertions.tuple(NavJobKind.RELOAD, NavJobStatus.RUNNING));
        assertThat(loaded.events()).extracting(NewEvent::type).containsExactly("marketdata.nav-updated",
                "marketdata.nav-job-finished", "marketdata.nav-job-advanced");
        assertThat(column("select coalesce(history_from::text, '-') from marketdata.followed_scheme"))
                .containsExactly("-");
    }

    @Test
    void withNothingLeftToFetchOnlyTheReloadIsStarted() throws Exception {
        UUID id = jobs.startBackfill(LocalDate.parse("2025-03-25"));

        apply(load(id, 1, fetch(id, 1)));

        assertThat(PUBLISHER.requests()).isEmpty();
        assertThat(jobs.jobs()).extracting(NavJob::kind)
                .containsExactlyInAnyOrder(NavJobKind.BACKFILL, NavJobKind.RELOAD);
    }

    @Test
    void aDirectGrowthBackfillGoesBackFiveYearsAndTwoWeeksWithNoFundFollowed() {
        jdbc.sql("delete from marketdata.followed_scheme").update();

        LocalDate before = DirectGrowthFixtures.target();
        jobs.startDirectGrowthBackfill();

        assertThat(jobs.jobs()).singleElement().satisfies(job -> {
            assertThat(job.kind()).isEqualTo(NavJobKind.BACKFILL);
            assertThat(job.targetFrom()).isBetween(before, DirectGrowthFixtures.target());
        });
        assertThat(column("select scope from marketdata.nav_job")).containsExactly("DIRECT_GROWTH");
    }

    @Test
    void aDirectGrowthLoadStoresFollowedAndDirectGrowthRowsOnly() throws Exception {
        PUBLISHER.schemes(6);
        PUBLISHER.describe(1, DirectGrowthFixtures.EQUITY, "Regular Plan", "Growth");
        PUBLISHER.describe(2, DirectGrowthFixtures.EQUITY, "Direct Plan", "Growth");
        PUBLISHER.describe(3, DirectGrowthFixtures.EQUITY, "Regular Plan", "Growth");
        PUBLISHER.describe(4, DirectGrowthFixtures.EQUITY, "Direct Plan", "IDCW");
        PUBLISHER.describe(5, DirectGrowthFixtures.ETF, "Direct Plan", "Growth");
        PUBLISHER.describe(6, DirectGrowthFixtures.EQUITY, "Direct Plan", "Cumulative");
        UUID id = jobs.startDirectGrowthBackfill();

        apply(load(id, 1, fetch(id, 1)));

        assertThat(column("select distinct scheme_code from marketdata.nav order by 1"))
                .containsExactly("1", "2", "6");
        assertThat(column("select scheme_code from marketdata.nav_scheme order by 1"))
                .containsExactly("1", "2", "6");
        assertThat(column("select concat_ws(' ', followed_only, direct_growth_too) from marketdata.nav_file"))
                .containsExactly("t t");
    }

    @Test
    void startingADirectGrowthBackfillMarksTheFollowedOnlyFilesAndNoOthers() {
        storedFile("held", true);
        storedFile("daily", false);

        jobs.startDirectGrowthBackfill();

        assertThat(column("select sha256 from marketdata.nav_file where direct_growth_too"))
                .containsExactly("held");
    }

    @Test
    void aHeldBackfillMarksNothing() throws Exception {
        storedFile("held", true);
        PUBLISHER.describe(2, DirectGrowthFixtures.EQUITY, "Direct Plan", "Growth");
        UUID id = jobs.startBackfill(TARGET);

        apply(load(id, 1, fetch(id, 1)));

        assertThat(column("select scope from marketdata.nav_job")).containsExactly("HELD");
        assertThat(column("select distinct scheme_code from marketdata.nav")).containsExactly("1");
        assertThat(column("select count(*) from marketdata.nav_file where direct_growth_too")).containsExactly("0");
    }

    @Test
    void aDirectGrowthBackfillIsRefusedWhenOffWhileAJobRunsAndWithoutHistory() {
        storedFile("held", true);
        var off = new JdbcNavJobs(new JobTables(jdbc), launcher, transactions, clock,
                withBackfill(false, properties.historyUrl()));
        assertThatThrownBy(off::startDirectGrowthBackfill)
                .isInstanceOf(NavJobNotAllowedException.class)
                .hasMessageContaining("switched off");

        UUID reload = jobs.start(NavJobKind.RELOAD);
        assertThatThrownBy(jobs::startDirectGrowthBackfill).isInstanceOf(NavJobNotAllowedException.class);
        jobs.cancel(reload);

        jdbc.sql("delete from marketdata.nav_coverage").update();
        assertThatThrownBy(jobs::startDirectGrowthBackfill)
                .isInstanceOf(NavJobNotAllowedException.class)
                .hasMessageContaining("daily collection");

        assertThat(column("select count(*) from marketdata.nav_file where direct_growth_too")).containsExactly("0");
    }

    private void storedFile(String sha256, boolean followedOnly) {
        jdbc.sql("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at, followed_only) "
                        + "values (?, 'HISTORY', 'url', 'x.gz', 1, '2025-02-01T00:00:00Z', ?)")
                .params(sha256, followedOnly)
                .update();
    }

    private NavProperties withBackfill(boolean enabled, URI historyUrl) {
        return new NavProperties(properties.latestUrl(), historyUrl, true, false, ZoneId.of("Asia/Kolkata"),
                properties.cacheDir(), properties.maxBytes(), 1, properties.maxHeldPercent(), 7, 31, enabled,
                properties.backfillGap(), properties.maxJumpPercent(), properties.jumpMaxGapDays());
    }

    private WorkflowDefinition backfill(NavProperties settings) {
        return backfill(settings, new JobTables(jdbc));
    }

    private WorkflowDefinition backfill(NavProperties settings, JobTables tables) {
        var source = new com.financeengine.marketdata.internal.nav.fetch.AmfiNavSource(
                new com.financeengine.marketdata.internal.nav.fetch.AmfiSettings(settings.latestUrl(),
                        settings.historyUrl(), cache, settings.maxBytes(), Duration.ofSeconds(10)), clock);
        return new NavBackfillWorkflow(source, null, tables, clock, settings).definition();
    }

    private WorkflowDefinition registered() {
        return workflows.stream().filter(flow -> flow.name().equals("marketdata.nav-backfill"))
                .findFirst().orElseThrow();
    }

    private static String input(UUID job, int sequence) {
        return "{\"jobId\":\"" + job + "\",\"sequence\":" + sequence + "}";
    }

    private StepResult fetch(UUID job, int sequence) throws Exception {
        return execute(registered(), 0, input(job, sequence));
    }

    private StepResult load(UUID job, int sequence, StepResult fetched) throws Exception {
        return execute(registered(), 1, fetched.outputJson());
    }

    private static StepResult execute(WorkflowDefinition workflow, int step, String input) throws Exception {
        var definition = workflow.steps().get(step);
        return definition.handler()
                .execute(new StepContext(UUID.randomUUID(), definition.name(), 1, "key", input));
    }

    private void apply(StepResult step) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> step.writes().run());
    }

    private List<String> column(String query) {
        return jdbc.sql(query).query(String.class).list();
    }
}
