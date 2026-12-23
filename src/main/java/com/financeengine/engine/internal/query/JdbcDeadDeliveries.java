package com.financeengine.engine.internal.query;

import com.financeengine.engine.api.DeadDeliveries;
import com.financeengine.engine.api.DeadDelivery;
import com.financeengine.engine.api.DeadDeliveryNotFoundException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Reads dead deliveries from the engine's tables and hands them back to the relay. */
@Component
class JdbcDeadDeliveries implements DeadDeliveries {

    private static final Logger log = LoggerFactory.getLogger(JdbcDeadDeliveries.class);

    private final JdbcClient jdbc;
    private final Clock clock;

    JdbcDeadDeliveries(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public List<DeadDelivery> dead(int limit) {
        return jdbc.sql("""
                select d.event_id, d.consumer, o.event_type, o.event_version, d.attempts, d.last_error,
                       o.trace_id, o.occurred_at, d.finished_at
                from engine.event_delivery d join engine.outbox o on o.id = d.event_id
                where d.status = 'DEAD'
                order by d.finished_at desc, d.event_id, d.consumer
                limit ?
                """)
                .param(limit)
                .query((row, number) -> delivery(row))
                .list();
    }

    // Changing the delivery only while it is DEAD lets one of several retries through. The last
    // error stays, as the history of the delivery.
    @Override
    public void retry(UUID eventId, String consumer) {
        int requeued = jdbc.sql("""
                update engine.event_delivery
                set status = 'PENDING', attempts = 0, available_at = ?, finished_at = null
                where event_id = ? and consumer = ? and status = 'DEAD'
                """)
                .params(now(), eventId, consumer)
                .update();
        if (requeued == 0) {
            throw new DeadDeliveryNotFoundException(eventId, consumer);
        }
        log.info("Delivery of event {} to {} is to be retried", eventId, consumer);
    }

    // timestamptz holds microseconds; anything finer would be rounded, possibly upwards.
    private OffsetDateTime now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
    }

    private static DeadDelivery delivery(ResultSet row) throws SQLException {
        return new DeadDelivery(
                row.getObject("event_id", UUID.class),
                row.getString("consumer"),
                row.getString("event_type"),
                row.getInt("event_version"),
                row.getInt("attempts"),
                row.getString("last_error"),
                row.getString("trace_id"),
                row.getObject("occurred_at", OffsetDateTime.class).toInstant(),
                row.getObject("finished_at", OffsetDateTime.class).toInstant());
    }
}
