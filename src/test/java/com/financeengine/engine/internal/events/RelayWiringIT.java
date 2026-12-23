package com.financeengine.engine.internal.events;

import static com.financeengine.engine.internal.events.RelayFixture.insertEvent;
import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.RetryPolicy;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.engine.internal.events.RelayFixture.Recorder;
import com.financeengine.support.DatabaseTest;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The relay as the application wires it, with the loop off so that the test runs the passes. */
@DatabaseTest
@Import(RelayWiringIT.Consumers.class)
class RelayWiringIT {

    private static final String FLOW = "test.started-by-event";

    @TestConfiguration(proxyBeanMethods = false)
    static class Consumers {

        @Bean
        Recorder starter() {
            return new Recorder("test.starter");
        }

        @Bean
        WorkflowDefinition startedByEvent() {
            StepDefinition step = new StepDefinition("only", context -> new StepResult("{}", List.of(), () -> { }),
                    new RetryPolicy(1, Duration.ZERO, 1, Duration.ZERO), Duration.ofMinutes(1));
            return new WorkflowDefinition(FLOW, 1, List.of(step), Optional.empty(), false);
        }
    }

    @Autowired
    private Recorder starter;

    @Autowired
    private EventRelay relay;

    @Autowired
    private RelayLoop loop;

    @Autowired
    private WorkflowLauncher launcher;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void forget() {
        starter.received.clear();
        starter.behaviour = event -> { };
    }

    @Test
    void theRelayIsOffInTests() {
        assertThat(loop.isRunning()).isFalse();
    }

    @Test
    void aRunStartedByAHandlerIsKeptWhenItReturns() {
        starter.behaviour = event -> launcher.start(FLOW, "from-" + event.id(), "{}");
        insertEvent(jdbc);

        relay.runPass();

        assertThat(count("workflow_run")).isEqualTo(1);
        assertThat(count("step_run")).isEqualTo(1);
    }

    @Test
    void aRunStartedByAHandlerIsRolledBackWhenItThrows() {
        starter.behaviour = event -> {
            launcher.start(FLOW, "from-" + event.id(), "{}");
            throw new IllegalStateException();
        };
        insertEvent(jdbc);

        relay.runPass();

        assertThat(starter.received).hasSize(1);
        assertThat(count("workflow_run")).isZero();
        assertThat(count("step_run")).isZero();
    }

    private int count(String table) {
        return jdbc.sql("select count(*) from engine." + table).query(Integer.class).single();
    }
}
