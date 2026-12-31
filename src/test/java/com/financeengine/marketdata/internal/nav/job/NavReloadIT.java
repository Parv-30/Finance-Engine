package com.financeengine.marketdata.internal.nav.job;

import static com.financeengine.marketdata.internal.nav.job.JobTestFiles.row;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunQuery;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.RunSummary;
import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJob;
import com.financeengine.marketdata.api.NavJobKind;
import com.financeengine.marketdata.api.NavJobStatus;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import com.financeengine.support.DatabaseTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Reload jobs run to their end by the engine's workers and the relay. */
@DatabaseTest
@DirtiesContext
class NavReloadIT {

    private static final String WORKFLOW = "marketdata.nav-reload";

    @TempDir
    private static Path cache;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.marketdata.nav.cache-dir", cache::toString);
        registry.add("finance.marketdata.nav.min-rows", () -> "1");
        registry.add("finance.marketdata.nav.max-held-percent", () -> "100");
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
        registry.add("finance.engine.relay.enabled", () -> "true");
        registry.add("finance.engine.relay.poll", () -> "20ms");
    }

    @Autowired
    private NavJobs jobs;

    @Autowired
    private NavHistory history;

    @Autowired
    private EngineRuns runs;

    @Autowired
    private NavLoader loader;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private JdbcClient jdbc;

    private JobTestFiles files;

    @BeforeEach
    void storeThreeFiles() {
        files = new JobTestFiles(cache, loader, transaction);
        // A zero with no earlier price yet: skipped.
        files.load("first", row(1, "0", "02-Jan-2025"), row(1, "11", "03-Jan-2025"));
        jdbc.sql("delete from marketdata.nav where nav_date = '2025-01-03'").update();
        files.load("second", row(1, "10", "01-Jan-2025"));
        // As a backfill leaves it: only followed funds are stored, and none is followed yet.
        jdbc.sql("insert into marketdata.nav_file (sha256, source, url, path, size_bytes, fetched_at, followed_only) "
                + "values ('third', 'HISTORY', 'url', 'third.gz', 1, '2025-02-01T00:02:00Z', true)").update();
        files.load("third", row(2, "20", "05-Jan-2025"), row(2, "20", "12-Jan-2025"), row(2, "20", "19-Jan-2025"),
                row(3, "30", "05-Jan-2025"));
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                + "values (1, '2025-01-31', '2025-01-20', '2025-01-01')").update();
    }

    @Test
    void aReloadLoadsEveryStoredFileAndLeavesCoverageAlone() throws Exception {
        assertThat(column("select reason from marketdata.nav_held")).isEmpty();
        assertThat(column("select scheme_code from marketdata.nav where scheme_code > 1")).isEmpty();
        history.follow(2);

        UUID job = jobs.start(NavJobKind.RELOAD);
        await(() -> job(job).status() == NavJobStatus.FINISHED);
        await(() -> runs(job).stream().allMatch(run -> run.status() == RunStatus.SUCCEEDED));

        assertThat(runs(job)).extracting(RunSummary::runKey)
                .containsExactlyInAnyOrder(key(job, 1), key(job, 2), key(job, 3));
        assertThat(column("select reason || ' ' || raw_line from marketdata.nav_held"))
                .containsExactly("zero NAV after a real price " + row(1, "0", "02-Jan-2025"));
        assertThat(column("select scheme_code || ' ' || nav_date from marketdata.nav where scheme_code > 1 order by 1"))
                .containsExactly("2 2025-01-05", "2 2025-01-12", "2 2025-01-19");
        assertThat(column("select concat_ws(' ', covered_through, full_from, files_from) "
                + "from marketdata.nav_coverage")).containsExactly("2025-01-31 2025-01-20 2025-01-01");
        assertThat(column("select history_from from marketdata.followed_scheme")).containsExactly("2025-01-01");
        // The first file's later price had been removed, so its reload stores it and says so.
        assertThat(column("select aggregate_id from engine.outbox where event_type = 'marketdata.nav-updated'"))
                .containsExactlyInAnyOrder("first", "third");
        assertThat(column("select payload from engine.outbox where event_type = 'marketdata.nav-job-finished'"))
                .containsExactly("{\"jobId\":\"" + job + "\",\"kind\":\"RELOAD\"}");
    }

    @Test
    void aFailedRunStopsTheChainAndRetryingItResumes() throws Exception {
        Path second = cache.resolve("second.gz");
        byte[] content = Files.readAllBytes(second);
        Files.delete(second);

        UUID job = jobs.start(NavJobKind.RELOAD);
        await(() -> runs(job).stream().anyMatch(run -> run.status() == RunStatus.FAILED));

        assertThat(job(job).status()).isEqualTo(NavJobStatus.RUNNING);
        assertThat(job(job).sequence()).isEqualTo(2);
        assertThat(runs(job)).hasSize(2);

        Files.write(second, content);
        runs.retry(run(job, 2).orElseThrow().id());
        await(() -> job(job).status() == NavJobStatus.FINISHED);
        await(() -> run(job, 3).map(run -> run.status() == RunStatus.SUCCEEDED).orElse(false));

        assertThat(runs(job)).hasSize(3);
    }

    private NavJob job(UUID id) {
        return jobs.jobs().stream().filter(job -> job.id().equals(id)).findFirst().orElseThrow();
    }

    private List<RunSummary> runs(UUID job) {
        return runs.runs(new RunQuery(Optional.of(WORKFLOW), Optional.empty(), 200)).stream()
                .filter(run -> run.runKey().startsWith("job-" + job))
                .toList();
    }

    private Optional<RunSummary> run(UUID job, int sequence) {
        return runs(job).stream().filter(run -> run.runKey().equals(key(job, sequence))).findFirst();
    }

    private static String key(UUID job, int sequence) {
        return "job-" + job + "-" + sequence;
    }

    private List<String> column(String query) {
        return jdbc.sql(query).query(String.class).list();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException, IOException {
        long deadline = System.nanoTime() + 30_000_000_000L;
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("still waiting").isLessThan(deadline);
            Thread.sleep(20);
        }
    }
}
