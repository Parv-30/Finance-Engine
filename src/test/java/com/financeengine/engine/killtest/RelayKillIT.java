package com.financeengine.engine.killtest;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.support.ChildApplication;
import com.financeengine.support.DatabaseTest;
import java.sql.Connection;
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
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kills a second process running the engine in the middle of a delivery, then starts another. The
 * consumer exists only in those processes: see {@link RelayKillTestMain}.
 */
@DatabaseTest
class RelayKillIT {

    private static final Duration PATIENCE = Duration.ofSeconds(60);

    // Any number but the one the test run itself holds on this database.
    private static final long DONE_LOCK = 7_031_002L;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EventPublisher publisher;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private DataSource dataSource;

    private final List<ChildApplication> children = new ArrayList<>();

    @BeforeEach
    void createTheEffectsTable() {
        // No unique key, so that a write applied twice would show.
        jdbc.sql("create table if not exists engine.killtest_effect (event_id uuid not null, process text not null)")
                .update();
    }

    @AfterEach
    void leaveNoProcessBehind() {
        children.forEach(ChildApplication::close);
    }

    @AfterEach
    void stopHoldingDeliveries() {
        jdbc.sql("drop trigger if exists killtest_hold_done on engine.event_delivery").update();
        jdbc.sql("drop function if exists engine.killtest_hold_done()").update();
    }

    @AfterAll
    static void dropTheEffectsTable(@Autowired JdbcClient jdbc) {
        jdbc.sql("drop table if exists engine.killtest_effect").update();
    }

    @Test
    void aDeliveryKilledInItsHandlerIsMadeAgainAndAppliedOnce() throws Exception {
        String eventId = publishEvent();

        ChildApplication first = startChild("handler-first", true);
        first.awaitOutput(RelayKillTestMain.WRITE_RAN, PATIENCE);
        // The handler has written and its transaction still holds the delivery.
        assertThat(deliveryIsUnlocked()).isFalse();

        first.kill();

        restartAndAssertAppliedOnce("handler-second", eventId);
    }

    @Test
    void aDeliveryKilledWhileBeingMarkedDoneIsMadeAgainAndAppliedOnce() throws Exception {
        holdDeliveriesBeingMarkedDone();
        String eventId = publishEvent();

        try (Connection lock = dataSource.getConnection(); Statement statement = lock.createStatement()) {
            lock.setAutoCommit(false);
            statement.execute("select pg_advisory_xact_lock(" + DONE_LOCK + ")");

            ChildApplication first = startChild("done-first", false);
            await(this::markingDoneIsBlocked);
            // The handler has returned, and what it wrote must not be committed without DONE.
            assertThat(column("select process from engine.killtest_effect")).isEmpty();

            first.kill();
            lock.rollback();
        }

        restartAndAssertAppliedOnce("done-second", eventId);
    }

    private String publishEvent() {
        transaction.executeWithoutResult(status -> publisher.publish(
                new NewEvent(RelayKillTestMain.EVENT_TYPE, 1, "only", "{}")));
        return column("select id::text from engine.outbox").getFirst();
    }

    private void holdDeliveriesBeingMarkedDone() {
        jdbc.sql("create or replace function engine.killtest_hold_done() returns trigger language plpgsql as "
                + "'begin perform pg_advisory_xact_lock(" + DONE_LOCK + "); return new; end'").update();
        jdbc.sql("create trigger killtest_hold_done before update on engine.event_delivery for each row "
                + "when (new.status = 'DONE') execute function engine.killtest_hold_done()").update();
    }

    private boolean markingDoneIsBlocked() {
        return jdbc.sql("""
                select count(*) from pg_stat_activity
                where datname = current_database() and wait_event_type = 'Lock' and wait_event = 'advisory'
                    and query like '%update engine.event_delivery%'
                """).query(Long.class).single() == 1;
    }

    private void restartAndAssertAppliedOnce(String name, String eventId) throws Exception {
        // The database ends the dead process's transaction once it notices.
        await(this::deliveryIsUnlocked);
        assertThat(column("select status || ' ' || attempts from engine.event_delivery"))
                .containsExactly("PENDING 0");
        assertThat(column("select process from engine.killtest_effect")).isEmpty();

        ChildApplication second = startChild(name, false);
        await(() -> column("select status from engine.event_delivery").equals(List.of("DONE")));
        second.kill();

        assertThat(column("select event_id || ' ' || consumer || ' ' || status || ' ' || attempts "
                + "from engine.event_delivery"))
                .containsExactly(eventId + " " + RelayKillTestMain.CONSUMER + " DONE 0");
        assertThat(column("select event_id || ' ' || process from engine.killtest_effect"))
                .containsExactly(eventId + " " + name);
        assertThat(children).noneMatch(ChildApplication::isAlive);
    }

    private ChildApplication startChild(String name, boolean waitsBeforeCommit) throws Exception {
        ChildApplication child = ChildApplication.start(RelayKillTestMain.class, "relay-" + name, Map.of(
                "finance.engine.relay.enabled", "true",
                "finance.engine.relay.poll", "100ms",
                RelayKillTestMain.PROCESS_NAME, name,
                RelayKillTestMain.WAITS, Boolean.toString(waitsBeforeCommit)));
        children.add(child);
        child.awaitOutput(ChildApplication.CONNECTED_TO + "finance_engine_test", PATIENCE);
        return child;
    }

    private boolean deliveryIsUnlocked() {
        return column("select consumer from engine.event_delivery for update skip locked").size() == 1;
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
