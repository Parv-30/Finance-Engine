package com.financeengine.portfolio.internal.service;

import com.financeengine.portfolio.internal.config.PortfolioProperties;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.stereotype.Component;

/** Today's date where the funds trade. */
@Component
class Today {

    private final Clock clock;
    private final PortfolioProperties properties;

    Today(Clock clock, PortfolioProperties properties) {
        this.clock = clock;
        this.properties = properties;
    }

    LocalDate date() {
        return LocalDate.ofInstant(clock.instant(), properties.zone());
    }
}
