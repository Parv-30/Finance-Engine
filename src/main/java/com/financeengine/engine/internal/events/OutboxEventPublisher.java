package com.financeengine.engine.internal.events;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.platform.trace.TraceContext;
import java.time.Clock;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Component
class OutboxEventPublisher implements EventPublisher {

    private final JdbcClient jdbc;
    private final Clock clock;

    OutboxEventPublisher(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public void publish(NewEvent event) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("An event is published inside the transaction of its change");
        }
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS).atOffset(ZoneOffset.UTC);
        jdbc.sql("""
                insert into engine.outbox
                    (id, event_type, event_version, aggregate_id, payload, trace_id, occurred_at,
                     available_at, attempts)
                values (?, ?, ?, ?, ?, ?, ?, ?, 0)
                """)
                .params(UUID.randomUUID(), event.type(), event.version(), event.aggregateId(),
                        event.payloadJson(), TraceContext.currentId().orElseGet(TraceContext::newId), now, now)
                .update();
    }
}
