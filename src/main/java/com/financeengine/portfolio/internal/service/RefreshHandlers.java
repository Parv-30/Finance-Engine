package com.financeengine.portfolio.internal.service;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.EventHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** The events after which the rows are brought up to date. Their payloads are not needed. */
@Configuration(proxyBeanMethods = false)
class RefreshHandlers {

    @Bean
    EventHandler portfolioAllot(Refresh refresh, PlatformTransactionManager transactions) {
        return handler("portfolio.allot", "marketdata.nav-updated", refresh, transactions);
    }

    @Bean
    EventHandler portfolioReallot(Refresh refresh, PlatformTransactionManager transactions) {
        return handler("portfolio.reallot", "marketdata.nav-corrected", refresh, transactions);
    }

    @Bean
    EventHandler portfolioAllotAfterJob(Refresh refresh, PlatformTransactionManager transactions) {
        return handler("portfolio.allot-after-job", "marketdata.nav-job-finished", refresh, transactions);
    }

    private static EventHandler handler(String consumer, String eventType, Refresh refresh,
            PlatformTransactionManager transactions) {
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        return new EventHandler() {
            @Override
            public String consumerName() {
                return consumer;
            }

            @Override
            public String eventType() {
                return eventType;
            }

            @Override
            public int eventVersion() {
                return 1;
            }

            // Joins the relay's transaction.
            @Override
            public void handle(Event event) {
                transaction.executeWithoutResult(status -> refresh.run());
            }
        };
    }
}
