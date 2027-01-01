package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcSuggestStore implements SuggestStore {

    private final JdbcClient jdbc;

    JdbcSuggestStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<String, BigDecimal> strengths() {
        Map<String, BigDecimal> strengths = new HashMap<>();
        jdbc.sql("select topic, strength from interests.interest")
                .query(row -> {
                    strengths.put(row.getString("topic"), row.getBigDecimal("strength"));
                });
        return strengths;
    }

    @Override
    public List<ActivityRow> activities() {
        return jdbc.sql("""
                        select kind, item_type, item_id, topic, at, source_event_id
                        from interests.activity order by at, id
                        """)
                .query((row, number) -> activity(row))
                .list();
    }

    private static ActivityRow activity(ResultSet row) throws SQLException {
        String type = row.getString("item_type");
        ItemRef item = type == null ? null : new ItemRef(ItemType.valueOf(type), row.getString("item_id"));
        return new ActivityRow(row.getString("kind"), item, row.getString("topic"),
                row.getObject("at", OffsetDateTime.class).toInstant(),
                row.getObject("source_event_id", UUID.class));
    }
}
