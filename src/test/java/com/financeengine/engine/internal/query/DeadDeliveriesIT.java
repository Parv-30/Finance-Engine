package com.financeengine.engine.internal.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.DeadDelivery;
import com.financeengine.engine.api.DeadDeliveryNotFoundException;
import com.financeengine.support.DatabaseTest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class DeadDeliveriesIT {

    private static final Instant THEN = Instant.parse("2026-12-20T10:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-23T10:00:00Z");
    private static final String ERROR = "java.lang.IllegalStateException";

    @Autowired
    private JdbcClient jdbc;

    private JdbcDeadDeliveries deliveries() {
        return new JdbcDeadDeliveries(jdbc, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void listsOnlyDeadDeliveriesLastFailedFirst() {
        UUID older = event();
        UUID newer = event();
        delivery(older, "test.first", "DEAD", THEN);
        delivery(older, "test.done", "DONE", THEN);
        delivery(older, "test.waiting", "PENDING", null);
        delivery(newer, "test.first", "DEAD", THEN.plusSeconds(60));

        assertThat(deliveries().dead(50)).containsExactly(
                dead(newer, THEN.plusSeconds(60)), dead(older, THEN));
        assertThat(deliveries().dead(1)).containsExactly(dead(newer, THEN.plusSeconds(60)));
    }

    @Test
    void aRetryPutsOnlyThatDeliveryBackToWaiting() {
        UUID id = event();
        delivery(id, "test.first", "DEAD", THEN);
        delivery(id, "test.second", "DEAD", THEN);

        deliveries().retry(id, "test.first");

        assertThat(row(id, "test.first")).isEqualTo("PENDING|0|true|" + ERROR + "|true");
        assertThat(row(id, "test.second")).isEqualTo("DEAD|5|false|" + ERROR + "|false");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DONE", "PENDING"})
    void aDeliveryThatIsNotDeadIsNotRetried(String status) {
        UUID id = event();
        delivery(id, "test.first", status, THEN);

        assertThatThrownBy(() -> deliveries().retry(id, "test.first"))
                .isInstanceOf(DeadDeliveryNotFoundException.class);
        assertThat(row(id, "test.first")).startsWith(status + "|5|false");
    }

    @Test
    void anUnknownDeliveryIsNotFound() {
        UUID id = event();
        delivery(id, "test.first", "DEAD", THEN);

        assertThatThrownBy(() -> deliveries().retry(id, "test.unknown"))
                .isInstanceOf(DeadDeliveryNotFoundException.class);
        assertThatThrownBy(() -> deliveries().retry(UUID.randomUUID(), "test.first"))
                .isInstanceOf(DeadDeliveryNotFoundException.class);
    }

    private static DeadDelivery dead(UUID eventId, Instant failedAt) {
        return new DeadDelivery(eventId, "test.first", "test.loaded", 1, 5, ERROR, "trace-1", THEN, failedAt);
    }

    private UUID event() {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                insert into engine.outbox
                    (id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at,
                     available_at, attempts)
                values (?, 'test.loaded', 1, 'abc', '{"amount":"98765.43"}', 'trace-1', ?, ?, 0)
                """).params(id, column(THEN), column(THEN)).update();
        return id;
    }

    private void delivery(UUID eventId, String consumer, String status, Instant finishedAt) {
        jdbc.sql("""
                insert into engine.event_delivery
                    (event_id, consumer, status, attempts, available_at, last_error, finished_at)
                values (?, ?, ?, 5, ?, ?, ?)
                """).params(eventId, consumer, status, column(THEN), ERROR,
                finishedAt == null ? null : column(finishedAt)).update();
    }

    /** Status, attempts, due now, last error, not finished. */
    private String row(UUID eventId, String consumer) {
        return jdbc.sql("""
                select status, attempts, available_at, last_error, finished_at from engine.event_delivery
                where event_id = ? and consumer = ?
                """)
                .params(eventId, consumer)
                .query((rs, number) -> String.join("|", rs.getString("status"), rs.getString("attempts"),
                        String.valueOf(rs.getObject("available_at", OffsetDateTime.class).toInstant().equals(NOW)),
                        rs.getString("last_error"),
                        String.valueOf(rs.getObject("finished_at") == null)))
                .single();
    }

    private static OffsetDateTime column(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
