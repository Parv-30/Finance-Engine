package com.financeengine.engine.internal.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** The event relay, which hands outbox events to their consumers. */
@Validated
@ConfigurationProperties("finance.engine.relay")
public record RelayProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("1s")
        @NotNull(message = "finance.engine.relay.poll is required")
        @DurationMin(nanos = 1, message = "finance.engine.relay.poll must be positive")
        Duration poll,
        @DefaultValue("5")
        @Min(value = 1, message = "finance.engine.relay.max-attempts must be at least 1")
        int maxAttempts) {
}
