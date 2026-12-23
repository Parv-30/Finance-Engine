package com.financeengine.marketdata.killtest;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.marketdata.internal.nav.workflow.FakePublisher;
import com.financeengine.support.ChildApplication;
import com.financeengine.support.ChildMain;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Kills a second process collecting NAVs, then starts another. This process only starts the run
 * and serves the made-up files: its own workers and scheduler are off.
 */
@DatabaseTest
class NavKillIT {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    @TempDir
    private Path cache;

    private final FakePublisher publisher = new FakePublisher();
    private final List<ChildApplication> children = new ArrayList<>();

    @AfterEach
    void leaveNoProcessBehind() {
        try {
            children.forEach(ChildApplication::close);
        } finally {
            publisher.close();
        }
    }

    @Test
    void aRunKilledDuringADownloadStoresEverythingOnceAfterARestart() throws Exception {
        publisher.stallNextRequest();
        launcher.start("marketdata.nav-collection", "manual:kill", "{}");
        ChildApplication first = startChild("download-first");
        await(() -> !publisher.requests().isEmpty());

        first.kill();

        assertThat(column("select status from engine.step_run")).containsExactly("RUNNING");
        assertNothingIsStored();
        restartAndAssertOneCompleteRun("download-second", "fetch-latest");
    }

    @Test
    void aRunKilledDuringALoadStoresEverythingOnceAfterARestart() throws Exception {
        launcher.start("marketdata.nav-collection", "manual:kill", "{}");
        try (Connection lock = dataSource.getConnection(); Statement statement = lock.createStatement()) {
            lock.setAutoCommit(false);
            // The first statement of a load's writes asks for this lock, inside the completion transaction.
            statement.execute("lock table marketdata.nav_held in exclusive mode");
            ChildApplication first = startChild("load-first");
            await(this::loadIsWaitingForTheLock);

            first.kill();
            lock.rollback();
        }
        // The database ends the dead process's transaction once it notices.
        await(() -> column("select id::text from engine.step_run where step_name = 'load-latest' "
                + "for update skip locked").size() == 1);

        assertThat(column("select status from engine.step_run order by seq"))
                .containsExactly("SUCCEEDED", "RUNNING");
        assertNothingIsStored();
        restartAndAssertOneCompleteRun("load-second", "load-latest");
    }

    private ChildApplication startChild(String name) throws Exception {
        ChildApplication child = ChildApplication.start(ChildMain.class, "nav-" + name, Map.ofEntries(
                Map.entry("finance.marketdata.nav.latest-url", publisher.latestUrl()),
                Map.entry("finance.marketdata.nav.history-url", publisher.historyUrl()),
                Map.entry("finance.marketdata.nav.cache-dir", cache.toString()),
                Map.entry("finance.marketdata.nav.min-rows", "1"),
                Map.entry("finance.marketdata.nav.schedule-enabled", "false"),
                Map.entry("finance.engine.scheduler.enabled", "false"),
                Map.entry("finance.engine.workers.enabled", "true"),
                Map.entry("finance.engine.workers.count", "1"),
                Map.entry("finance.engine.workers.poll", "100ms"),
                Map.entry("finance.engine.lease.duration", "2s"),
                Map.entry("finance.engine.lease.heartbeat", "500ms"),
                Map.entry("finance.engine.recovery-interval", "200ms")));
        children.add(child);
        child.awaitOutput(ChildApplication.CONNECTED_TO + "finance_engine_test", PATIENCE);
        return child;
    }

    private void assertNothingIsStored() {
        for (String table : List.of("marketdata.nav", "marketdata.nav_scheme", "marketdata.nav_file",
                "marketdata.nav_coverage", "engine.outbox")) {
            assertThat(column("select count(*)::text from " + table)).as(table).containsExactly("0");
        }
    }

    private void restartAndAssertOneCompleteRun(String name, String interrupted) throws Exception {
        ChildApplication second = startChild(name);
        await(() -> column("select status from engine.workflow_run").equals(List.of("SUCCEEDED")));
        second.kill();

        assertThat(column("select scheme_code || ' ' || nav_date || ' ' || nav from marketdata.nav "
                + "order by scheme_code, nav_date")).containsExactly(
                        "900001 2026-12-21 12.21",
                        "900001 2026-12-22 12.3400",
                        "900002 2026-12-21 10.45",
                        "900002 2026-12-22 10.5000",
                        "900003 2018-07-02 1002.12345678",
                        "900005 2026-12-21 1000");
        assertThat(column("select count(*)::text from marketdata.nav_held")).containsExactly("0");
        assertThat(column("select covered_through::text from marketdata.nav_coverage"))
                .containsExactly(LocalDate.now(ZoneId.of("Asia/Kolkata")).toString());
        assertThat(column("select aggregate_id from engine.outbox order by occurred_at"))
                .containsExactlyElementsOf(column("select sha256 from marketdata.nav_file order by source desc"));
        assertThat(column("select s.step_name || ' ' || a.attempt || ' ' || a.outcome from engine.step_attempt a "
                + "join engine.step_run s on s.id = a.step_run_id where s.step_name = '" + interrupted
                + "' order by a.attempt"))
                .containsExactly(interrupted + " 1 LEASE_EXPIRED", interrupted + " 2 SUCCEEDED");
        assertThat(column("select count(*)::text from engine.step_attempt")).containsExactly("5");
        assertThat(children).noneMatch(ChildApplication::isAlive);
    }

    private boolean loadIsWaitingForTheLock() {
        return jdbc.sql("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock'
                    and query like 'lock table marketdata.nav_held%'
                """).query(Long.class).single() == 1;
    }

    private List<String> column(String query) {
        return jdbc.sql(query).query(String.class).list();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + PATIENCE.toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("waited %s", PATIENCE).isLessThan(deadline);
            Thread.sleep(50);
        }
    }
}
