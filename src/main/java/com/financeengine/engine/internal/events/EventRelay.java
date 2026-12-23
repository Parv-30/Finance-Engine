package com.financeengine.engine.internal.events;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.internal.config.RelayProperties;
import com.financeengine.platform.trace.TraceContext;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Hands outbox events to their consumers, with one delivery for each consumer (ADR 0016). A
 * handler runs in the transaction that marks its delivery done, so its writes are applied once.
 *
 * <p>Only the type of a failure is stored or logged, as messages may hold private values.
 */
@Component
class EventRelay {

    private static final Logger log = LoggerFactory.getLogger(EventRelay.class);

    private static final int BATCH = 100;
    private static final Duration FIRST_WAIT = Duration.ofSeconds(10);
    private static final int WAIT_GROWTH = 3;
    private static final Duration LONGEST_WAIT = Duration.ofHours(1);

    private static final String PENDING = "PENDING";
    private static final String DONE = "DONE";
    private static final String DEAD = "DEAD";

    private final ConsumerRegistry consumers;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final int maxAttempts;

    EventRelay(ConsumerRegistry consumers, JdbcClient jdbc, PlatformTransactionManager transactionManager,
            Clock clock, RelayProperties properties) {
        this.consumers = consumers;
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.maxAttempts = properties.maxAttempts();
    }

    private record Delivery(String consumer, Event event) {
    }

    /**
     * Publishes a batch of waiting events, then makes at most one delivery.
     *
     * @return true if there may be more to do at once
     */
    boolean runPass() {
        boolean fullBatch = fanOut() == BATCH;
        boolean delivered = deliverNext();
        return fullBatch || delivered;
    }

    /** Events another pass holds are skipped, so that no delivery is added twice. */
    private int fanOut() {
        return transaction.execute(status -> {
            OffsetDateTime now = column(now());
            List<Event> events = jdbc.sql("""
                    select * from engine.outbox where published_at is null
                    order by occurred_at limit ?
                    for update skip locked
                    """)
                    .param(BATCH)
                    .query((rs, row) -> event(rs))
                    .list();
            events.forEach(event -> publish(event, now));
            return events.size();
        });
    }

    private void publish(Event event, OffsetDateTime now) {
        consumers.consumersOf(event.type(), event.version()).forEach(handler -> jdbc.sql("""
                insert into engine.event_delivery (event_id, consumer, status, attempts, available_at)
                values (?, ?, ?, 0, ?)
                """)
                .params(event.id(), handler.consumerName(), PENDING, now)
                .update());
        jdbc.sql("update engine.outbox set published_at = ? where id = ?")
                .params(now, event.id())
                .update();
    }

    private boolean deliverNext() {
        AtomicReference<Delivery> taken = new AtomicReference<>();
        try {
            return transaction.execute(status -> {
                lockDue().ifPresent(delivery -> {
                    taken.set(delivery);
                    handle(delivery);
                });
                return taken.get() != null;
            });
        } catch (RuntimeException | Error e) {
            Delivery delivery = taken.get();
            if (delivery == null) {
                throw e;
            }
            TraceContext.runWith(delivery.event().traceId(), () -> recordFailure(delivery, e));
            return true;
        }
    }

    // A consumer that is no longer registered leaves its deliveries waiting.
    private Optional<Delivery> lockDue() {
        return jdbc.sql("""
                select d.consumer, o.*
                from engine.event_delivery d join engine.outbox o on o.id = d.event_id
                where d.status = ? and d.available_at <= ? and d.consumer = any (?)
                order by d.available_at, o.occurred_at
                limit 1
                for update of d skip locked
                """)
                .params(PENDING, column(now()), consumers.names())
                .query((rs, row) -> new Delivery(rs.getString("consumer"), event(rs)))
                .optional();
    }

    private void handle(Delivery delivery) {
        TraceContext.runWith(delivery.event().traceId(), () -> {
            consumers.named(delivery.consumer()).handle(delivery.event());
            // A statement must follow the handler's writes: it fails if they left the transaction
            // aborted, where a commit alone could quietly roll back.
            jdbc.sql("""
                    update engine.event_delivery set status = ?, finished_at = ?
                    where event_id = ? and consumer = ?
                    """)
                    .params(DONE, column(now()), delivery.event().id(), delivery.consumer())
                    .update();
        });
    }

    /** In its own transaction, as the handler's was rolled back. */
    private void recordFailure(Delivery delivery, Throwable failure) {
        String type = failure.getClass().getName();
        UUID eventId = delivery.event().id();
        transaction.executeWithoutResult(status -> jdbc.sql("""
                select attempts from engine.event_delivery
                where event_id = ? and consumer = ? and status = ?
                for update
                """)
                .params(eventId, delivery.consumer(), PENDING)
                .query(Integer.class)
                .optional()
                .ifPresent(earlier -> addAttempt(delivery, earlier + 1, type)));
    }

    private void addAttempt(Delivery delivery, int attempts, String type) {
        boolean dead = attempts >= maxAttempts;
        Instant now = now();
        jdbc.sql("""
                update engine.event_delivery
                set status = ?, attempts = ?, available_at = ?, last_error = ?, finished_at = ?
                where event_id = ? and consumer = ?
                """)
                .params(dead ? DEAD : PENDING, attempts, column(dead ? now : now.plus(waitAfter(attempts))), type,
                        dead ? column(now) : null, delivery.event().id(), delivery.consumer())
                .update();
        log.warn("Event consumer {} failed on event {} with {}; attempt {}, now {}", delivery.consumer(),
                delivery.event().id(), type, attempts, dead ? DEAD : PENDING);
    }

    private static Duration waitAfter(int attempts) {
        Duration wait = FIRST_WAIT;
        for (int i = 1; i < attempts && wait.compareTo(LONGEST_WAIT) < 0; i++) {
            wait = wait.multipliedBy(WAIT_GROWTH);
        }
        return wait.compareTo(LONGEST_WAIT) < 0 ? wait : LONGEST_WAIT;
    }

    private static Event event(ResultSet rs) throws SQLException {
        return new Event(rs.getObject("id", UUID.class), rs.getString("event_type"), rs.getInt("event_version"),
                rs.getString("aggregate_id"), rs.getString("payload"), rs.getString("trace_id"),
                rs.getObject("occurred_at", OffsetDateTime.class).toInstant());
    }

    // timestamptz holds microseconds; anything finer would be rounded, possibly upwards.
    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static OffsetDateTime column(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
