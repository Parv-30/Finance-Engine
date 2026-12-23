package com.financeengine.engine.killtest;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.support.ChildApplication;
import com.financeengine.support.DatabaseTest;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Kills a second process running the engine in the middle of a step, then starts another. The
 * workflow exists only in those processes: see {@link KillTestMain}.
 */
@DatabaseTest
class EngineKillIT {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    private static final Map<String, String> SETTINGS = Map.of(
            "finance.engine.workers.enabled", "true",
            "finance.engine.workers.count", "1",
            "finance.engine.workers.poll", "100ms",
            "finance.engine.lease.duration", "2s",
            "finance.engine.lease.heartbeat", "500ms",
            "finance.engine.recovery-interval", "200ms");

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private DataSource dataSource;

    private final List<ChildApplication> children = new ArrayList<>();

    @BeforeEach
    void createTheStepsTable() {
        // No unique key, so that a write applied twice would show.
        jdbc.sql("create table if not exists engine.killtest_row (run_id uuid not null, attempt int not null)")
                .update();
    }

    @AfterEach
    void leaveNoProcessBehind() {
        children.forEach(ChildApplication::close);
    }

    @AfterAll
    static void dropTheStepsTable(@Autowired JdbcClient jdbc) {
        jdbc.sql("drop table if exists engine.killtest_row").update();
    }

    @Test
    void aStepKilledDuringItsHandlerRunsAgain() throws Exception {
        ChildApplication first = startChild("handler-first");
        first.awaitOutput(KillTestMain.HANDLER_WAITING, PATIENCE);

        first.kill();

        assertNothingWasApplied();
        restartAndAssertOneCompleteRun("handler-second");
    }

    @Test
    void aStepKilledInsideTheCompletionTransactionRunsAgain() throws Exception {
        ChildApplication first = startChild("completion-first");
        first.awaitOutput(KillTestMain.HANDLER_WAITING, PATIENCE);

        try (Connection lock = dataSource.getConnection(); Statement statement = lock.createStatement()) {
            lock.setAutoCommit(false);
            // The last statement of completion changes the run: the step, its writes and its event
            // are then all done and not committed.
            statement.execute("select id from engine.workflow_run for no key update");
            first.release();
            await(this::completionIsBlockedOnTheRun);
            assertThat(first.output()).contains(KillTestMain.WRITES_RAN);
            assertNothingWasApplied();

            first.kill();
            lock.rollback();
        }
        // The database ends the dead process's transaction once it notices.
        await(this::stepIsUnlocked);

        assertNothingWasApplied();
        restartAndAssertOneCompleteRun("completion-second");
    }

    private ChildApplication startChild(String name) throws Exception {
        ChildApplication child = ChildApplication.start(KillTestMain.class, "engine-" + name, SETTINGS);
        children.add(child);
        child.awaitOutput(ChildApplication.CONNECTED_TO + "finance_engine_test", PATIENCE);
        return child;
    }

    private void assertNothingWasApplied() {
        assertThat(column("select status from engine.step_run")).containsExactly("RUNNING");
        assertThat(column("select status from engine.workflow_run")).containsExactly("RUNNING");
        assertThat(count("engine.killtest_row")).isZero();
        assertThat(count("engine.outbox")).isZero();
    }

    private void restartAndAssertOneCompleteRun(String name) throws Exception {
        ChildApplication second = startChild(name);
        await(() -> column("select status from engine.workflow_run").equals(List.of("SUCCEEDED")));
        second.kill();

        String runId = column("select id::text from engine.workflow_run").getFirst();
        assertThat(column("select status || ' ' || attempt from engine.step_run")).containsExactly("SUCCEEDED 2");
        assertThat(column("select attempt || ' ' || outcome from engine.step_attempt order by attempt"))
                .containsExactly("1 LEASE_EXPIRED", "2 SUCCEEDED");
        assertThat(column("select run_id || ' ' || attempt from engine.killtest_row")).containsExactly(runId + " 2");
        assertThat(column("select aggregate_id from engine.outbox")).containsExactly(runId);
        assertThat(children).noneMatch(ChildApplication::isAlive);
    }

    private boolean completionIsBlockedOnTheRun() {
        return jdbc.sql("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock'
                    and query like '%update engine.workflow_run%'
                """).query(Long.class).single() == 1;
    }

    private boolean stepIsUnlocked() {
        return column("select id::text from engine.step_run for update skip locked").size() == 1;
    }

    private List<String> column(String query) {
        return jdbc.sql(query).query(String.class).list();
    }

    private long count(String table) {
        return jdbc.sql("select count(*) from " + table).query(Long.class).single();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException, SQLException {
        long deadline = System.nanoTime() + PATIENCE.toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).as("waited %s", PATIENCE).isLessThan(deadline);
            Thread.sleep(50);
        }
    }
}
