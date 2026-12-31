package com.financeengine.web.internal.alerts;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("finance.alerts")
record AlertProperties(
        @DefaultValue("10") BigDecimal fundFallPercent,
        @DefaultValue("20") BigDecimal shareFallPercent,
        @DefaultValue("90") int fallDays,
        @DefaultValue("4") int navStaleDays,
        @DefaultValue("10") int stuckDays) {

    AlertProperties {
        if (fundFallPercent.signum() <= 0 || shareFallPercent.signum() <= 0 || fallDays < 1 || navStaleDays < 0
                || stuckDays < 0) {
            throw new IllegalArgumentException("finance.alerts: the fall percents and fall-days must be above 0, "
                    + "and nav-stale-days and stuck-days at least 0");
        }
    }
}
