package com.financeengine.interests.internal.activity;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import com.financeengine.interests.api.Interests;
import com.financeengine.support.DatabaseTest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;

@DatabaseTest
class LearningIT {

    @Autowired
    private Interests interests;

    @Autowired
    @Qualifier("interestsLearn")
    private EventHandler learn;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void aHintIsLearnedAndAResetErasesIt() {
        interests.setHint(List.of("banking"));
        learn.handle(new Event(UUID.randomUUID(), "interests.changed", 1, "owner", "{}", "trace", Instant.now()));

        assertThat(jdbc.sql("select topic from interests.interest").query(String.class).list())
                .containsExactly("banking");
        assertThat(jdbc.sql("select payload from engine.outbox where event_type = 'interests.changed'")
                .query(String.class).list()).containsExactly("{}");

        interests.reset();

        assertThat(interests.profile().learned()).isEmpty();
        assertThat(jdbc.sql("select count(*) from interests.interest").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from interests.state where reset_at is not null")
                .query(Integer.class).single()).isOne();
    }
}
