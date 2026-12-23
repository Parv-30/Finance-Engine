package com.financeengine.engine.internal.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/** The engine settings that belong to no one part of it. */
@Validated
@ConfigurationProperties("finance.engine")
public record EngineProperties(
        @DefaultValue("10s")
        @NotNull(message = "finance.engine.recovery-interval is required")
        @DurationMin(nanos = 1, message = "finance.engine.recovery-interval must be positive")
        Duration recoveryInterval) {
}
