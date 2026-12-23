package com.financeengine.marketdata.internal.nav.store;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.marketdata.api.HeldReview;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
class NavReviewConfiguration {

    @Bean
    HeldReview heldReview(JdbcTemplate jdbc, PlatformTransactionManager transactions, EventPublisher events,
            Clock clock) {
        return new JdbcHeldReview(jdbc, transactions, events, clock);
    }
}
