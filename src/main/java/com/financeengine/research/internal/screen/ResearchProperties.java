package com.financeengine.research.internal.screen;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** When figures and prices count as old. A bad value stops startup. */
@ConfigurationProperties("finance.research")
record ResearchProperties(@DefaultValue("18") int staleMonths,
        @DefaultValue("10") int stalePriceDays) {

    ResearchProperties {
        if (staleMonths < 1 || stalePriceDays < 0) {
            throw new IllegalArgumentException("finance.research.stale-months must be at least 1 "
                    + "and stale-price-days at least 0");
        }
    }
}
