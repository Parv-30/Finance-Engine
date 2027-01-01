package com.financeengine.interests.internal.activity;

import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

class JdbcActivityStore implements ActivityStore {

    private final JdbcClient jdbc;

    JdbcActivityStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Instant> lock() {
        jdbc.sql("insert into interests.state (revision) values (0) on conflict (only_row) do nothing")
                .update();
        // A list, as the column is null until the first reset.
        return jdbc.sql("select reset_at from interests.state for update")
                .query((row, number) -> Optional.ofNullable(row.getObject("reset_at", OffsetDateTime.class))
                        .map(OffsetDateTime::toInstant))
                .single();
    }

    @Override
    public boolean add(Activity activity) {
        ItemRef item = activity.item();
        return jdbc.sql("""
                        insert into interests.activity (kind, item_type, item_id, topic, at, day, source_event_id)
                        values (?, ?, ?, ?, ?, ?, ?)
                        on conflict do nothing
                        """)
                .param(activity.kind().name())
                .param(item == null ? null : item.type().name())
                .param(item == null ? null : item.id())
                .param(activity.topic())
                .param(column(activity.at()))
                .param(activity.day())
                .param(activity.sourceEventId())
                .update() == 1;
    }

    @Override
    public List<Activity> all() {
        return jdbc.sql("select * from interests.activity order by id")
                .query((row, number) -> activity(row))
                .list();
    }

    @Override
    public void removeHints() {
        jdbc.sql("delete from interests.activity where kind = 'HINT'").update();
    }

    @Override
    public void replaceStrengths(Map<String, BigDecimal> strengths, Instant asOf) {
        jdbc.sql("delete from interests.interest").update();
        strengths.forEach((topic, strength) -> jdbc.sql(
                "insert into interests.interest (topic, strength, as_of) values (?, ?, ?)")
                .params(topic, strength, column(asOf))
                .update());
    }

    @Override
    public void raiseRevision() {
        jdbc.sql("update interests.state set revision = revision + 1").update();
    }

    @Override
    public void erase(Instant at) {
        jdbc.sql("delete from interests.activity").update();
        jdbc.sql("delete from interests.interest").update();
        jdbc.sql("update interests.state set revision = revision + 1, reset_at = ?")
                .param(column(at))
                .update();
    }

    private static Activity activity(ResultSet row) throws SQLException {
        String type = row.getString("item_type");
        return new Activity(Activity.Kind.valueOf(row.getString("kind")),
                type == null ? null : new ItemRef(ItemType.valueOf(type), row.getString("item_id")),
                row.getString("topic"),
                row.getObject("at", OffsetDateTime.class).toInstant(),
                row.getObject("day", LocalDate.class),
                row.getObject("source_event_id", UUID.class));
    }

    private static OffsetDateTime column(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
