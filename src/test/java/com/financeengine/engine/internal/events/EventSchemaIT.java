package com.financeengine.engine.internal.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class EventSchemaIT {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void eventDeliveryColumns() {
        assertThat(strings("""
                select column_name || ' ' || data_type
                    || case is_nullable when 'YES' then ' null' else '' end
                from information_schema.columns
                where table_schema = 'engine' and table_name = 'event_delivery'
                order by ordinal_position
                """)).containsExactly("event_id uuid", "consumer text", "status text", "attempts integer",
                "available_at timestamp with time zone", "last_error text null",
                "finished_at timestamp with time zone null");
    }

    @Test
    void oneDeliveryPerEventAndConsumerOfAnEventThatExists() {
        UUID event = RelayFixture.insertEvent(jdbc);
        insertDelivery(event);

        assertThatThrownBy(() -> insertDelivery(event)).isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> insertDelivery(UUID.randomUUID()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void dueDeliveriesAndTheAttemptsOfAStepAreIndexed() {
        assertThat(strings("""
                select tablename || ' ' || regexp_replace(indexdef, '^.* USING btree ', '')
                from pg_indexes where schemaname = 'engine'
                """)).contains("event_delivery (status, available_at)", "step_attempt (step_run_id)");
    }

    @Test
    void eventsWaitingToBePublishedAreIndexed() {
        assertThat(strings("""
                select regexp_replace(indexdef, '^.* USING btree ', '')
                from pg_indexes where schemaname = 'engine' and indexname = 'outbox_unpublished'
                """)).containsExactly("(occurred_at) WHERE (published_at IS NULL)");
    }

    private void insertDelivery(UUID event) {
        jdbc.sql("""
                insert into engine.event_delivery (event_id, consumer, status, attempts, available_at)
                values (?, 'test.consumer', 'PENDING', 0, now())
                """).param(event).update();
    }

    private List<String> strings(String query) {
        return jdbc.sql(query).query(String.class).list();
    }
}
