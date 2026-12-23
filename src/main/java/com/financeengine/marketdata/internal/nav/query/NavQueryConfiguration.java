package com.financeengine.marketdata.internal.nav.query;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.NavHistory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class NavQueryConfiguration {

    @Bean
    NavHistory navHistory(JdbcClient jdbc) {
        return new JdbcNavHistory(jdbc);
    }

    @Bean
    FundCatalogue fundCatalogue(JdbcClient jdbc) {
        return new JdbcFundCatalogue(jdbc);
    }
}
