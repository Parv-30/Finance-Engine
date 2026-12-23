package com.financeengine.engine.internal.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.context.annotation.Configuration;

class RelayPropertiesTest {

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RelayProperties.class)
    static class Binding {
    }

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(Binding.class);

    @Test
    void theRelayIsOnUnlessSwitchedOff() {
        context.run(started -> assertThat(started.getBean(RelayProperties.class))
                .isEqualTo(new RelayProperties(true, Duration.ofSeconds(1), 5)));
    }

    @Test
    void settingsThatCannotWorkStopStartup() {
        context.withPropertyValues("finance.engine.relay.poll=0s")
                .run(started -> assertThat(started).hasFailed());
        context.withPropertyValues("finance.engine.relay.max-attempts=0")
                .run(started -> assertThat(started).hasFailed());
    }
}
