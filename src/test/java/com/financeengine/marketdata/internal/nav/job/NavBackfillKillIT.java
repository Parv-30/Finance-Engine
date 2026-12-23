package com.financeengine.marketdata.internal.nav.job;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.NavHistory;
import com.financeengine.marketdata.api.NavJobScope;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.support.ChildApplication;
import com.financeengine.support.ChildMain;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;

/**
 * Kills a second process in the middle of a backfill, once during a download and once during a
 * load, and lets a third finish the job. This process only starts the job and serves the files.
 */
@DatabaseTest
@DirtiesContext
class NavBackfillKillIT {

    private static final Duration PATIENCE = Duration.ofSeconds(90);

    @Autowired
    private NavJobs jobs;

    @Autowired
    private NavHistory history;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    @TempDir
    private Path cache;

    private final BackfillPublisher publisher = new BackfillPublisher();
    private final List<ChildApplication> children = new ArrayList<>();

    @AfterEach
    void leaveNoProcessBehind() {
        try {
            children.forEach(ChildApplication::close);
        } finally {
            publisher.close();
        }
    }

    // The same two funds are stored either way: followed by the owner, or one followed and one Direct Growth.
    @ParameterizedTest
    @EnumSource(NavJobScope.class)
    void aJobKilledMidwayLosesAndDuplicatesNothing(NavJobScope scope) throws Exception {
        boolean held = scope == NavJobScope.HELD;
        LocalDate target = held ? LocalDate.parse("2025-01-06") : DirectGrowthFixtures.target();
        LocalDate fullFrom = target.plusDays(73);
        jdbc.sql("insert into marketdata.nav_coverage (id, covered_through, full_from, files_from) "
                        + "values (1, ?, ?, ?)")
                .params(target.plusDays(84), fullFrom, fullFrom)
                .update();
        history.follow(1);
        if (held) {
            history.follow(2);
        } else {
            publisher.describe(1, DirectGrowthFixtures.EQUITY, "Regular Plan", "Growth");
            publisher.describe(2, DirectGrowthFixtures.EQUITY, "Direct Plan", "Growth");
            publisher.describe(3, DirectGrowthFixtures.EQUITY, "Regular Plan", "Growth");
        }
        publisher.stallAt(2);
        if (held) {
            jobs.startBackfill(target);
        } else {
            jobs.startDirectGrowthBackfill();
        }
        String firstFrom = target.plusDays(42).toString();

        ChildApplication first = startChild(scope + "-first");
        await(() -> publisher.requests().size() == 2);
        first.kill();
        assertThat(column("select files_from::text from marketdata.nav_coverage")).containsExactly(firstFrom);

        try (Connection lock = dataSource.getConnection(); Statement statement = lock.createStatement()) {
            lock.setAutoCommit(false);
            // The first statement of a load's writes asks for this lock, inside the completion transaction.
            statement.execute("lock table marketdata.nav_held in exclusive mode");
            ChildApplication second = startChild(scope + "-second");
            await(this::loadIsWaitingForTheLock);
            second.kill();
            lock.rollback();
        }
        assertThat(column("select files_from::text from marketdata.nav_coverage")).containsExactly(firstFrom);

        ChildApplication third = startChild(scope + "-third");
        await(() -> column("select status from marketdata.nav_job").equals(List.of("FINISHED", "FINISHED"))
                && column("select count(*)::text from engine.workflow_run where status <> 'SUCCEEDED'")
                        .equals(List.of("0")));
        third.kill();

        // Each weekday from the target to the day before what was covered, for the two funds, once.
        long days = target.datesUntil(fullFrom)
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY)
                .count();
        LocalDate firstDay = target.datesUntil(fullFrom)
                .filter(day -> day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY)
                .findFirst().orElseThrow();
        assertThat(column("select concat_ws(' ', scheme_code, count(*), min(nav_date)) "
                + "from marketdata.nav group by scheme_code order by scheme_code"))
                .containsExactly("1 " + days + " " + firstDay, "2 " + days + " " + firstDay);
        assertThat(column("select count(*)::text from marketdata.nav_held")).containsExactly("0");
        assertThat(column("select count(*)::text from marketdata.nav_file where followed_only"))
                .containsExactly("3");
        assertThat(column("select history_from::text from marketdata.followed_scheme"))
                .containsOnly(target.toString()).hasSize(held ? 2 : 1);
        assertThat(column("select count(*)::text from engine.outbox where event_type = 'marketdata.nav-updated'"))
                .containsExactly("3");
        assertThat(column("select count(*)::text from engine.outbox "
                + "where event_type = 'marketdata.nav-job-finished'")).containsExactly("2");
        // Three backfill runs and three reload runs.
        assertThat(column("select count(*)::text from engine.workflow_run")).containsExactly("6");
        assertThat(column("select count(*)::text from engine.step_attempt where outcome = 'LEASE_EXPIRED'"))
                .containsExactly("2");
        // The killed download is asked for again; the killed load asks for nothing.
        String second = target.plusDays(11) + ".." + target.plusDays(41);
        assertThat(publisher.requests()).containsExactly(firstFrom + ".." + target.plusDays(72), second, second,
                target + ".." + target.plusDays(30));
        assertThat(children).noneMatch(ChildApplication::isAlive);
    }

    private ChildApplication startChild(String name) throws Exception {
        ChildApplication child = ChildApplication.start(ChildMain.class, "backfill-" + name, Map.ofEntries(
                Map.entry("finance.marketdata.nav.history-url", publisher.historyUrl()),
                Map.entry("finance.marketdata.nav.latest-url", "http://127.0.0.1:1/latest"),
                Map.entry("finance.marketdata.nav.cache-dir", cache.toString()),
                Map.entry("finance.marketdata.nav.backfill-gap", "1s"),
                Map.entry("finance.marketdata.nav.schedule-enabled", "false"),
                Map.entry("finance.engine.scheduler.enabled", "false"),
                Map.entry("finance.engine.workers.enabled", "true"),
                Map.entry("finance.engine.workers.count", "1"),
                Map.entry("finance.engine.workers.poll", "100ms"),
                Map.entry("finance.engine.relay.enabled", "true"),
                Map.entry("finance.engine.relay.poll", "100ms"),
                Map.entry("finance.engine.lease.duration", "2s"),
                Map.entry("finance.engine.lease.heartbeat", "500ms"),
                Map.entry("finance.engine.recovery-interval", "200ms")));
        children.add(child);
        child.awaitOutput(ChildApplication.CONNECTED_TO + "finance_engine_test", PATIENCE);
        return child;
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
