package com.financeengine.engine.internal.events;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Made-up consumers, a clock the test moves and outbox rows written as a step writes them. */
final class RelayFixture {

    static final Instant START = Instant.parse("2026-12-23T10:00:00Z");
    static final String TYPE = "test.loaded";

    static final class MovableClock extends Clock {

        private volatile Instant now = START;

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    /** Keeps what it was given, then does what the test asks. */
    static final class Recorder implements EventHandler {

        final List<Event> received = new CopyOnWriteArrayList<>();
        private final String name;
        private final String type;
        private final int version;
        volatile Consumer<Event> behaviour = event -> { };

        Recorder(String name) {
            this(name, TYPE, 1);
        }

        Recorder(String name, String type, int version) {
            this.name = name;
            this.type = type;
            this.version = version;
        }

        @Override
        public String consumerName() {
            return name;
        }

        @Override
        public String eventType() {
            return type;
        }

        @Override
        public int eventVersion() {
            return version;
        }

        @Override
        public void handle(Event event) {
            received.add(event);
            behaviour.accept(event);
        }
    }

    static UUID insertEvent(JdbcClient jdbc, String type, int version) {
        UUID id = UUID.randomUUID();
        OffsetDateTime occurred = START.atOffset(ZoneOffset.UTC);
        jdbc.sql("""
                insert into engine.outbox
                    (id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at,
                     available_at, attempts)
                values (?, ?, ?, 'abc', '{"rows":2}', 'trace-of-the-step', ?, ?, 0)
                """).params(id, type, version, occurred, occurred).update();
        return id;
    }

    static UUID insertEvent(JdbcClient jdbc) {
        return insertEvent(jdbc, TYPE, 1);
    }

    private RelayFixture() {
    }
}
