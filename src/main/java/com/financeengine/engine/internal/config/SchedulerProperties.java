package com.financeengine.engine.internal.config;

import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("finance.engine.scheduler")
public record SchedulerProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("30s")
        @NotNull(message = "finance.engine.scheduler.tick is required")
        @DurationMin(nanos = 1, message = "finance.engine.scheduler.tick must be positive")
        Duration tick) {
}
