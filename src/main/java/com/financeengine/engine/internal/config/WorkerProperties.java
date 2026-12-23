package com.financeengine.engine.internal.config;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("finance.engine.workers")
public record WorkerProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("2")
        @Min(value = 1, message = "finance.engine.workers.count must be at least 1")
        @Max(value = 8, message = "finance.engine.workers.count must be at most 8")
        int count,
        @DefaultValue("1s")
        @NotNull(message = "finance.engine.workers.poll is required")
        @DurationMin(nanos = 1, message = "finance.engine.workers.poll must be positive")
        Duration poll) {
}
