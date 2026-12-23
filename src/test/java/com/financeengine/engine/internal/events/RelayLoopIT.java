package com.financeengine.engine.internal.events;

import static com.financeengine.engine.internal.events.RelayFixture.insertEvent;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.internal.events.RelayFixture.Recorder;
import com.financeengine.support.DatabaseTest;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

/** The context is closed afterwards, so that no relay keeps running under later tests. */
@DatabaseTest
@TestPropertySource(properties = {"finance.engine.relay.enabled=true", "finance.engine.relay.poll=20ms"})
@Import(RelayLoopIT.Consumers.class)
@DirtiesContext
class RelayLoopIT {

    @TestConfiguration(proxyBeanMethods = false)
    static class Consumers {

        @Bean
        Recorder listener() {
            return new Recorder("test.listener");
        }
    }

    @Autowired
    private Recorder listener;

    @Autowired
    private RelayLoop loop;

    @Autowired
    private JdbcClient jdbc;

    @Test
    void deliversFromItsOwnThreadUntilStopped() throws InterruptedException {
        CountDownLatch delivered = new CountDownLatch(1);
        listener.behaviour = event -> delivered.countDown();
        assertThat(loop.isRunning()).isTrue();

        insertEvent(jdbc);

        assertThat(delivered.await(10, TimeUnit.SECONDS)).isTrue();
        loop.stop();
        assertThat(loop.isRunning()).isFalse();
        assertThat(jdbc.sql("select status from engine.event_delivery").query(String.class).single())
                .isEqualTo("DONE");
    }
}
