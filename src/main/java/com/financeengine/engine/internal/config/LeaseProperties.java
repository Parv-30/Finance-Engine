package com.financeengine.engine.internal.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("finance.engine.lease")
public record LeaseProperties(
        @DefaultValue("30s")
        @NotNull(message = "finance.engine.lease.duration is required")
        @DurationMin(nanos = 1, message = "finance.engine.lease.duration must be positive")
        Duration duration,
        @DefaultValue("10s")
        @NotNull(message = "finance.engine.lease.heartbeat is required")
        @DurationMin(nanos = 1, message = "finance.engine.lease.heartbeat must be positive")
        Duration heartbeat) {

    @AssertTrue(message = "finance.engine.lease.heartbeat must be at most half of finance.engine.lease.duration")
    public boolean isHeartbeatAtMostHalfTheDuration() {
        return duration == null || heartbeat == null || heartbeat.compareTo(duration.dividedBy(2)) <= 0;
    }
}
