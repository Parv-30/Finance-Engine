package com.financeengine.interests.internal.topics;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcCompanyTagStore implements CompanyTagStore {

    private final JdbcClient jdbc;

    JdbcCompanyTagStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<UUID, Map<String, TagChange>> all() {
        Map<UUID, Map<String, TagChange>> changes = new HashMap<>();
        jdbc.sql("select company_id, topic, change from interests.company_topic")
                .query(row -> {
                    add(changes.computeIfAbsent(row.getObject("company_id", UUID.class), any -> new HashMap<>()), row);
                });
        return changes;
    }

    @Override
    public Map<String, TagChange> of(UUID companyId) {
        Map<String, TagChange> changes = new HashMap<>();
        jdbc.sql("select topic, change from interests.company_topic where company_id = ?")
                .param(companyId)
                .query(row -> {
                    add(changes, row);
                });
        return changes;
    }

    @Override
    public void replace(UUID companyId, Map<String, TagChange> changes) {
        jdbc.sql("delete from interests.company_topic where company_id = ?")
                .param(companyId)
                .update();
        changes.forEach((topic, change) -> jdbc.sql(
                "insert into interests.company_topic (company_id, topic, change) values (?, ?, ?)")
                .params(companyId, topic, change.name())
                .update());
    }

    private static void add(Map<String, TagChange> changes, ResultSet row) throws SQLException {
        changes.put(row.getString("topic"), TagChange.valueOf(row.getString("change")));
    }
}
