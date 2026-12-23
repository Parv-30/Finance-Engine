package com.financeengine.engine.internal.events;

import static com.financeengine.engine.internal.events.RelayFixture.START;
import static com.financeengine.engine.internal.events.RelayFixture.TYPE;
import static com.financeengine.engine.internal.events.RelayFixture.insertEvent;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.engine.internal.config.RelayProperties;
import com.financeengine.engine.internal.events.RelayFixture.MovableClock;
import com.financeengine.engine.internal.events.RelayFixture.Recorder;
import com.financeengine.platform.trace.TraceContext;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
@ExtendWith(OutputCaptureExtension.class)
class EventRelayIT {

    private static final String PRIVATE = "holding 98765.43";

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    private final MovableClock clock = new MovableClock();
    private final Recorder first = new Recorder("test.first");
    private final Recorder second = new Recorder("test.second");

    private OutboxEventPublisher publisher;

    @BeforeEach
    void wire() {
        publisher = new OutboxEventPublisher(jdbc, clock);
    }

    private EventRelay relay(EventHandler... handlers) {
        return relay(5, handlers);
    }

    private EventRelay relay(int maxAttempts, EventHandler... handlers) {
        return new EventRelay(new ConsumerRegistry(List.of(handlers)), jdbc, transactions, clock,
                new RelayProperties(true, Duration.ofSeconds(1), maxAttempts));
    }

    private static void drain(EventRelay relay) {
        for (int passes = 0; relay.runPass(); passes++) {
            assertThat(passes).as("passes").isLessThan(1000);
        }
    }

    @Test
    void deliversAWaitingEventToEachConsumerOfItsTypeAndVersion() {
        UUID id = insertEvent(jdbc);
        Recorder laterVersion = new Recorder("test.later", TYPE, 2);
        Recorder otherType = new Recorder("test.other", "test.removed", 1);
        List<String> traceIds = new ArrayList<>();
        first.behaviour = event -> traceIds.add(TraceContext.currentId().orElse("none"));

        drain(relay(first, second, laterVersion, otherType));

        Event expected = new Event(id, TYPE, 1, "abc", "{\"rows\":2}", "trace-of-the-step", START);
        assertThat(first.received).containsExactly(expected);
        assertThat(second.received).containsExactly(expected);
        assertThat(laterVersion.received).isEmpty();
        assertThat(otherType.received).isEmpty();
        assertThat(traceIds).containsExactly("trace-of-the-step");
        assertThat(TraceContext.currentId()).isEmpty();
        assertThat(deliveries()).containsExactly("test.first DONE 0", "test.second DONE 0");
        assertThat(finishedAt("test.first")).isEqualTo(START);
        assertThat(unpublished()).isZero();
    }

    @Test
    void publishesAnEventThatNobodyConsumes() {
        insertEvent(jdbc, "test.unheard", 1);

        drain(relay(first));

        assertThat(unpublished()).isZero();
        assertThat(deliveries()).isEmpty();
        assertThat(first.received).isEmpty();
    }

    @Test
    void publishesAtMostOneHundredEventsAtATime() {
        for (int i = 0; i < 101; i++) {
            insertEvent(jdbc, "test.unheard", 1);
        }
        EventRelay relay = relay();

        assertThat(relay.runPass()).isTrue();
        assertThat(unpublished()).isEqualTo(1);
        assertThat(relay.runPass()).isFalse();
        assertThat(unpublished()).isZero();
    }

    @Test
    void aFailingConsumerBacksOffAndDiesWhileTheOtherCompletesOnce(CapturedOutput output) {
        insertEvent(jdbc);
        second.behaviour = event -> {
            throw new IllegalStateException(PRIVATE);
        };
        EventRelay relay = relay(first, second);

        drain(relay);

        Instant due = START;
        int attempt = 1;
        for (Duration wait : List.of(Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofSeconds(90),
                Duration.ofSeconds(270))) {
            assertThat(second.received).hasSize(attempt);
            assertThat(deliveries()).contains("test.second PENDING " + attempt);
            due = due.plus(wait);
            assertThat(availableAt("test.second")).isEqualTo(due);
            clock.advance(wait.minusMillis(1));
            drain(relay);
            assertThat(second.received).as("before it is due").hasSize(attempt);
            clock.advance(Duration.ofMillis(1));
            drain(relay);
            attempt++;
        }

        assertThat(second.received).hasSize(5);
        assertThat(first.received).hasSize(1);
        assertThat(deliveries()).containsExactly("test.first DONE 0", "test.second DEAD 5");
        assertThat(finishedAt("test.second")).isEqualTo(due);
        assertThat(lastError("test.second")).isEqualTo(IllegalStateException.class.getName());
        clock.advance(Duration.ofDays(1));
        drain(relay);
        assertThat(second.received).hasSize(5);
        assertThat(output).contains("test.second", IllegalStateException.class.getName())
                .doesNotContain(PRIVATE);
    }

    @Test
    void theWaitIsAtMostAnHour() {
        insertEvent(jdbc);
        first.behaviour = event -> {
            throw new IllegalStateException();
        };
        EventRelay relay = relay(100, first);
        for (int attempt = 1; attempt <= 40; attempt++) {
            drain(relay);
            clock.advance(Duration.ofHours(1));
        }

        assertThat(first.received).hasSize(40);
        assertThat(availableAt("test.first")).isEqualTo(clock.instant());
    }

    @Test
    void aHandlersWritesAreRolledBackWhenItThrows() {
        insertEvent(jdbc);
        first.behaviour = event -> {
            publisher.publish(new NewEvent("test.written", 1, "x", "{}"));
            throw new AssertionError(PRIVATE);
        };

        drain(relay(first));

        assertThat(written()).isZero();
        assertThat(deliveries()).containsExactly("test.first PENDING 1");
        assertThat(lastError("test.first")).isEqualTo(AssertionError.class.getName());
    }

    @Test
    void aHandlersWritesAreKeptOnceWhenItReturns() {
        insertEvent(jdbc);
        first.behaviour = event -> publisher.publish(new NewEvent("test.written", 1, "x", "{}"));

        drain(relay(first));

        assertThat(written()).isEqualTo(1);
        assertThat(deliveries()).containsExactly("test.first DONE 0");
    }

    /** The database refuses all further work, so the delivery must not be marked done. */
    @Test
    void aHandlerThatHidesAFailedStatementHasNotSucceeded() {
        insertEvent(jdbc);
        first.behaviour = event -> {
            publisher.publish(new NewEvent("test.written", 1, "x", "{}"));
            try {
                jdbc.sql("select 1 / 0").query(Integer.class).single();
            } catch (RuntimeException ignored) {
                // Stands for a handler that carries on.
            }
        };

        drain(relay(first));

        assertThat(written()).isZero();
        assertThat(deliveries()).containsExactly("test.first PENDING 1");
    }

    @Test
    void twoPassesAtOnceDoNotDeliverTheSameDelivery() throws Exception {
        insertEvent(jdbc);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        first.behaviour = event -> {
            entered.countDown();
            await(release);
        };
        EventRelay relay = relay(first);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<Boolean> one = threads.submit(relay::runPass);
            try {
                await(entered);
                Future<Boolean> other = threads.submit(relay::runPass);

                assertThat(within(other)).as("the other pass found work").isFalse();
                assertThat(first.received).hasSize(1);
            } finally {
                release.countDown();
            }
            assertThat(within(one)).isTrue();
        }
        assertThat(deliveries()).containsExactly("test.first DONE 0");
    }

    @Test
    void aPassLeavesAnEventThatAnotherIsPublishing() throws Exception {
        UUID id = insertEvent(jdbc);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            Future<?> other = threads.submit(() -> transaction.executeWithoutResult(status -> {
                jdbc.sql("select id from engine.outbox where id = ? for update").param(id).query().singleRow();
                locked.countDown();
                await(release);
            }));
            try {
                await(locked);
                Future<Boolean> pass = threads.submit(relay(first)::runPass);

                assertThat(within(pass)).isFalse();
                assertThat(deliveries()).isEmpty();
            } finally {
                release.countDown();
            }
            within(other);
        }
    }

    @Test
    void manyEventsAreEachDeliveredOnceByTwoRelays() throws Exception {
        int events = 60;
        for (int i = 0; i < events; i++) {
            insertEvent(jdbc);
        }
        EventRelay relay = relay(first, second);
        CyclicBarrier together = new CyclicBarrier(2);
        try (ExecutorService threads = Executors.newFixedThreadPool(2)) {
            List<Future<?>> drains = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                drains.add(threads.submit(() -> {
                    together.await();
                    drain(relay);
                    return null;
                }));
            }
            for (Future<?> drained : drains) {
                within(drained);
            }
        }

        assertThat(first.received).extracting(Event::id).doesNotHaveDuplicates().hasSize(events);
        assertThat(second.received).extracting(Event::id).doesNotHaveDuplicates().hasSize(events);
        assertThat(deliveries()).hasSize(2 * events).allMatch(delivery -> delivery.endsWith("DONE 0"));
    }

    @Test
    void aDeliveryForAConsumerThatIsGoneWaitsWithoutBlockingOthers() {
        insertEvent(jdbc);
        second.behaviour = event -> {
            throw new IllegalStateException();
        };
        drain(relay(first, second));
        clock.advance(Duration.ofHours(1));
        insertEvent(jdbc);

        drain(relay(first));

        assertThat(first.received).hasSize(2);
        assertThat(deliveries()).containsExactlyInAnyOrder(
                "test.first DONE 0", "test.first DONE 0", "test.second PENDING 1");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A pass that waits for a lock instead of skipping it fails here. */
    private static <T> T within(Future<T> future) throws InterruptedException, ExecutionException, TimeoutException {
        return future.get(5, TimeUnit.SECONDS);
    }

    private List<String> deliveries() {
        return jdbc.sql("""
                select concat_ws(' ', consumer, status, attempts) from engine.event_delivery
                order by consumer
                """).query(String.class).list();
    }

    private Instant availableAt(String consumer) {
        return time("available_at", consumer);
    }

    private Instant finishedAt(String consumer) {
        return time("finished_at", consumer);
    }

    private Instant time(String column, String consumer) {
        return jdbc.sql("select " + column + " from engine.event_delivery where consumer = ?")
                .param(consumer)
                .query((rs, row) -> rs.getObject(1, OffsetDateTime.class).toInstant())
                .single();
    }

    private String lastError(String consumer) {
        return jdbc.sql("select last_error from engine.event_delivery where consumer = ?")
                .param(consumer)
                .query(String.class)
                .single();
    }

    private int unpublished() {
        return jdbc.sql("select count(*) from engine.outbox where published_at is null")
                .query(Integer.class)
                .single();
    }

    private int written() {
        return jdbc.sql("select count(*) from engine.outbox where event_type = 'test.written'")
                .query(Integer.class)
                .single();
    }
}
