package com.financeengine.marketdata.internal.nav.job;

import static com.financeengine.marketdata.internal.nav.job.JobTestFiles.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobNotAllowedException;
import com.financeengine.marketdata.api.NavJobNotFoundException;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** The rules of a job, one step and one event at a time: no workers and no relay. */
@DatabaseTest
@DirtiesContext
class NavJobsIT {

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        registry.add("finance.marketdata.nav.min-rows", () -> "1");
    }

    @Autowired
    private NavJobs jobs;

    @Autowired
    private NavHistory history;

    @Autowired
    private List<EventHandler> handlers;

    @Autowired
    private List<WorkflowDefinition> workflows;

    @Autowired
    private NavLoader loader;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcClient jdbc;

    private JobTestFiles files;

    @BeforeEach
    void wire() {
        files = new JobTestFiles(cache, loader, transaction);
    }

    @Test
    void startingCreatesTheJobAndItsFirstRun() {
        UUID id = jobs.start(NavJobKind.RELOAD);

        assertThat(jobs.jobs()).singleElement().satisfies(job -> {
            assertThat(job.id()).isEqualTo(id);
            assertThat(job.kind()).isEqualTo(NavJobKind.RELOAD);
            assertThat(job.status()).isEqualTo(NavJobStatus.RUNNING);
            assertThat(job.sequence()).isEqualTo(1);
        });
        assertThat(runKeys()).containsExactly("job-" + id + "-1");
    }

    @Test
    void aSecondUnfinishedJobIsRefused() {
        jobs.start(NavJobKind.RELOAD);

        assertThatThrownBy(() -> jobs.start(NavJobKind.RELOAD)).isInstanceOf(NavJobNotAllowedException.class);

        assertThat(jobs.jobs()).hasSize(1);
        assertThat(runKeys()).hasSize(1);
    }

    @Test
    void aBackfillIsNotStartedWithoutTheDateItGoesBackTo() {
        assertThatThrownBy(() -> jobs.start(NavJobKind.BACKFILL)).isInstanceOf(NavJobNotAllowedException.class);

        assertThat(jobs.jobs()).isEmpty();
    }

    @Test
    void aRepeatedOrOldEventStartsNoSecondRun() {
        UUID id = jobs.start(NavJobKind.RELOAD);
        jdbc.sql("update marketdata.nav_job set sequence = 2").update();

        deliver(id, 2);
        deliver(id, 2);
        deliver(id, 1);
        deliver(UUID.randomUUID(), 2);

        assertThat(runKeys()).containsExactlyInAnyOrder("job-" + id + "-1", "job-" + id + "-2");
    }

    @Test
    void cancelStopsTheChain() throws Exception {
        files.load("first", row(1, "10", "01-Jan-2025"));
        files.load("second", row(1, "11", "02-Jan-2025"));
        UUID id = jobs.start(NavJobKind.RELOAD);
        jdbc.sql("update marketdata.nav_job set sequence = 2").update();

        jobs.cancel(id);
        deliver(id, 2);
        StepResult step = execute(id, 2);

        assertThat(jobs.jobs()).extracting(NavJob::status).containsExactly(NavJobStatus.CANCELLED);
        assertThat(runKeys()).containsExactly("job-" + id + "-1");
        assertThat(step.events()).isEmpty();
        // Another may then be started.
        assertThat(jobs.start(NavJobKind.RELOAD)).isNotEqualTo(id);
    }

    @Test
    void aStepPreparedBeforeACancelAppliesNothing() throws Exception {
        files.load("first", row(1, "10", "01-Jan-2025"));
        files.load("second", row(1, "11", "02-Jan-2025"));
        UUID id = jobs.start(NavJobKind.RELOAD);
        StepResult step = execute(id, 1);

        jobs.cancel(id);

        assertThatThrownBy(() -> apply(step)).isInstanceOf(IllegalStateException.class);
        assertThat(jobs.jobs()).extracting(NavJob::sequence).containsExactly(1);
    }

    @Test
    void onlyAKnownUnfinishedJobCanBeCancelled() {
        assertThatThrownBy(() -> jobs.cancel(UUID.randomUUID())).isInstanceOf(NavJobNotFoundException.class);
        UUID id = jobs.start(NavJobKind.RELOAD);
        jobs.cancel(id);

        assertThatThrownBy(() -> jobs.cancel(id)).isInstanceOf(NavJobNotAllowedException.class);
    }

    @Test
    void historyIsExtendedOnlyForTheFundsFollowedWhenTheJobBegan() throws Exception {
        files.load("first", row(1, "10", "01-Jan-2025"), row(1, "10", "08-Jan-2025"), row(1, "10", "15-Jan-2025"));
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                + "values (1, '2025-01-31', '2025-01-20', '2025-01-01')").update();
        history.follow(1);
        UUID id = jobs.start(NavJobKind.RELOAD);
        history.follow(2);

        StepResult step = execute(id, 1);
        apply(step);

        assertThat(jdbc.sql("select scheme_code || ' ' || coalesce(history_from::text, '-') "
                + "from marketdata.followed_scheme order by scheme_code").query(String.class).list())
                .containsExactly("1 2025-01-01", "2 -");
        assertThat(step.events()).extracting(NewEvent::type).containsExactly("marketdata.nav-job-finished");
        assertThat(jobs.jobs()).extracting(NavJob::status).containsExactly(NavJobStatus.FINISHED);
    }

    @Test
    void aBreakInAFundsPricesIsNotMarkedCovered() throws Exception {
        files.load("first", row(1, "10", "01-Jan-2025"), row(1, "10", "13-Jan-2025"), row(1, "10", "17-Jan-2025"));
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                + "values (1, '2025-01-31', '2025-01-20', '2025-01-01')").update();
        history.follow(1);
        UUID id = jobs.start(NavJobKind.RELOAD);

        apply(execute(id, 1));

        assertThat(jdbc.sql("select history_from::text from marketdata.followed_scheme")
                .query(String.class).list()).containsExactly("2025-01-13");
    }

    @Test
    void withNoStoredFileTheJobFinishesAtOnce() throws Exception {
        UUID id = jobs.start(NavJobKind.RELOAD);

        apply(execute(id, 1));

        assertThat(jobs.jobs()).extracting(NavJob::status).containsExactly(NavJobStatus.FINISHED);
    }

    private StepResult execute(UUID job, int sequence) throws Exception {
        var reload = workflows.stream().filter(flow -> flow.name().equals("marketdata.nav-reload"))
                .findFirst().orElseThrow();
        String input = "{\"jobId\":\"" + job + "\",\"sequence\":" + sequence + "}";
        return reload.steps().getFirst().handler()
                .execute(new StepContext(UUID.randomUUID(), "reload-file", 1, "key", input));
    }

    private void apply(StepResult step) {
        transaction.executeWithoutResult(status -> step.writes().run());
    }

    private void deliver(UUID job, int sequence) {
        EventHandler consumer = handlers.stream()
                .filter(handler -> handler.consumerName().equals("marketdata.nav-job"))
                .findFirst().orElseThrow();
        assertThat(consumer.eventType()).isEqualTo("marketdata.nav-job-advanced");
        consumer.handle(new Event(UUID.randomUUID(), consumer.eventType(), 1, job.toString(),
                "{\"jobId\":\"" + job + "\",\"sequence\":" + sequence + "}", "trace", Instant.EPOCH));
    }

    private List<String> runKeys() {
        return jdbc.sql("select run_key from engine.workflow_run").query(String.class).list();
    }
}
