package com.financeengine.engine.internal.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.platform.trace.TraceContext;
import com.financeengine.support.DatabaseTest;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@DatabaseTest
class EventPublisherIT {

    private static final NewEvent EVENT = new NewEvent("test.loaded", 1, "abc", "{\"rows\":2}");

    @Autowired
    private EventPublisher publisher;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void publishOutsideATransactionFailsAndWritesNothing() {
        assertThatThrownBy(() -> publisher.publish(EVENT)).isInstanceOf(IllegalStateException.class);

        assertThat(count()).isZero();
    }

    @Test
    void writesAnUnpublishedOutboxRowUnderTheCurrentTraceId() {
        TraceContext.runWith("trace-of-the-caller", () -> transaction().executeWithoutResult(
                status -> publisher.publish(EVENT)));

        Map<String, Object> row = jdbc.sql("select * from engine.outbox").query().singleRow();
        assertThat(row).containsEntry("event_type", "test.loaded")
                .containsEntry("event_version", 1)
                .containsEntry("aggregate_id", "abc")
                .containsEntry("payload", "{\"rows\":2}")
                .containsEntry("trace_id", "trace-of-the-caller")
                .containsEntry("attempts", 0)
                .containsEntry("published_at", null);
    }

    @Test
    void makesATraceIdWhenThereIsNone() {
        transaction().executeWithoutResult(status -> publisher.publish(EVENT));

        assertThat(jdbc.sql("select trace_id from engine.outbox").query(String.class).single()).isNotBlank();
    }

    @Test
    void theEventGoesWithTheCallersTransaction() {
        transaction().executeWithoutResult(status -> {
            publisher.publish(EVENT);
            status.setRollbackOnly();
        });

        assertThat(count()).isZero();
    }

    private TransactionTemplate transaction() {
        return new TransactionTemplate(transactions);
    }

    private int count() {
        return jdbc.sql("select count(*) from engine.outbox").query(Integer.class).single();
    }
}
