package com.financeengine.interests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.financeengine.support.DatabaseTest;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class InterestTablesIT {

    @Autowired
    private JdbcClient jdbc;

    @Test
    void theTablesAndColumnsOfTheRfcExist() {
        assertThat(columns("activity")).containsExactly(
                "id", "kind", "item_type", "item_id", "topic", "at", "day", "source_event_id");
        assertThat(columns("interest")).containsExactly("topic", "strength", "as_of");
        assertThat(columns("company_topic")).containsExactly("company_id", "topic", "change");
        assertThat(columns("state")).containsExactly("only_row", "revision", "reset_at");
    }

    @Test
    void anItemIsOpenedAtMostOnceADay() {
        activity("OPENED", "FUND", "100", null, "2027-01-01", null);
        activity("OPENED", "FUND", "100", null, "2027-01-02", null);
        activity("SAVED", "FUND", "100", null, "2027-01-01", null);
        activity("SAVED", "FUND", "100", null, "2027-01-01", null);

        assertRefused(() -> activity("OPENED", "FUND", "100", null, "2027-01-01", null));
    }

    @Test
    void anEventCountsEachCompanyOnce() {
        UUID event = UUID.randomUUID();
        activity("SHORTLISTED", "COMPANY", "a", null, "2027-01-01", event);
        activity("SHORTLISTED", "COMPANY", "b", null, "2027-01-01", event);

        assertRefused(() -> activity("SHORTLISTED", "COMPANY", "a", null, "2027-01-02", event));
    }

    @Test
    void aHintNamesATopicAndEveryOtherActivityAnItem() {
        activity("HINT", null, null, "clean-energy", "2027-01-01", null);

        assertRefused(() -> activity("HINT", "FUND", "100", "clean-energy", "2027-01-01", null));
        assertRefused(() -> activity("HINT", null, null, null, "2027-01-01", null));
        assertRefused(() -> activity("SAVED", null, null, "clean-energy", "2027-01-01", null));
        assertRefused(() -> activity("SAVED", "FUND", null, null, "2027-01-01", null));
        assertRefused(() -> activity("SAVED", null, "100", null, "2027-01-01", null));
        assertRefused(() -> activity("SHORTLISTED", "COMPANY", "a", null, "2027-01-01", null));
        assertRefused(() -> activity("SHORTLISTED", "FUND", "100", null, "2027-01-01", UUID.randomUUID()));
        assertRefused(() -> activity("SAVED", "FUND", "100", null, "2027-01-01", UUID.randomUUID()));
        assertRefused(() -> activity("BOUGHT", "FUND", "100", null, "2027-01-01", null));
    }

    @Test
    void aStrengthIsNeverNegative() {
        assertRefused(() -> jdbc.sql(
                "insert into interests.interest (topic, strength, as_of) values ('banking', -1, now())")
                .update());
    }

    @Test
    void aCompanyTopicIsEitherAddedOrRemoved() {
        UUID company = UUID.randomUUID();
        companyTopic(company, "banking", "ADDED");

        assertRefused(() -> companyTopic(company, "banking", "REMOVED"));
        assertRefused(() -> companyTopic(company, "telecom", "CHANGED"));
    }

    @Test
    void thereIsOnlyOneStateRow() {
        jdbc.sql("insert into interests.state (revision) values (1)").update();

        assertRefused(() -> jdbc.sql("insert into interests.state (revision) values (2)").update());
        assertRefused(() -> jdbc.sql("insert into interests.state (only_row, revision) values (false, 2)")
                .update());
    }

    private java.util.List<String> columns(String table) {
        return jdbc.sql("""
                        select column_name from information_schema.columns
                        where table_schema = 'interests' and table_name = :name
                        order by ordinal_position
                        """)
                .param("name", table)
                .query(String.class)
                .list();
    }

    private void activity(String kind, String itemType, String itemId, String topic, String day, UUID event) {
        jdbc.sql("""
                        insert into interests.activity (kind, item_type, item_id, topic, at, day, source_event_id)
                        values (?, ?, ?, ?, now(), ?::date, ?::uuid)
                        """)
                .params(java.util.Arrays.asList(
                        kind, itemType, itemId, topic, day, event == null ? null : event.toString()))
                .update();
    }

    private void companyTopic(UUID company, String topic, String change) {
        jdbc.sql("insert into interests.company_topic (company_id, topic, change) values (?, ?, ?)")
                .params(company, topic, change)
                .update();
    }

    private static void assertRefused(Runnable write) {
        assertThatThrownBy(write::run).isInstanceOf(DataIntegrityViolationException.class);
    }
}
