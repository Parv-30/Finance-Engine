package com.financeengine.engine.internal.worker;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.financeengine.engine.internal.config.EngineConfiguration;
import com.financeengine.engine.internal.config.EngineProperties;
import com.financeengine.engine.internal.config.LeaseProperties;
import com.financeengine.engine.internal.config.SchedulerProperties;
import com.financeengine.engine.internal.config.WorkerProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class EnginePropertiesTest {

    private final ApplicationContextRunner application =
            new ApplicationContextRunner().withUserConfiguration(EngineConfiguration.class);

    @Test
    void defaultsAreThoseOfTheDesign() {
        application.run(context -> {
            assertThat(context.getBean(SchedulerProperties.class))
                    .isEqualTo(new SchedulerProperties(true, Duration.ofSeconds(30)));
            assertThat(context.getBean(WorkerProperties.class))
                    .isEqualTo(new WorkerProperties(true, 2, Duration.ofSeconds(1)));
            assertThat(context.getBean(LeaseProperties.class))
                    .isEqualTo(new LeaseProperties(Duration.ofSeconds(30), Duration.ofSeconds(10)));
            assertThat(context.getBean(EngineProperties.class))
                    .isEqualTo(new EngineProperties(Duration.ofSeconds(10)));
        });
    }

    @Test
    void acceptsTheLimits() {
        application.withPropertyValues(
                        "finance.engine.workers.count=8",
                        "finance.engine.lease.duration=20s",
                        "finance.engine.lease.heartbeat=10s")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @CsvSource({
            "finance.engine.scheduler.tick, 0s",
            "finance.engine.workers.count, 0",
            "finance.engine.workers.count, 9",
            "finance.engine.workers.poll, -1s",
            "finance.engine.lease.duration, 0s",
            "finance.engine.lease.heartbeat, 0s",
            "finance.engine.lease.heartbeat, 16s",
            "finance.engine.recovery-interval, 0s",
    })
    void aBadValueStopsStartupNamingTheProperty(String property, String value) {
        application.withPropertyValues(property + "=" + value)
                .run(context -> assertThat(context).getFailure().rootCause().hasMessageContaining(property));
    }

    @Test
    void aValueThatCannotBeReadStopsStartupNamingTheProperty() {
        application.withPropertyValues("finance.engine.workers.poll=soon")
                .run(context -> assertThat(context).getFailure()
                        .hasStackTraceContaining("finance.engine.workers.poll"));
    }
}
