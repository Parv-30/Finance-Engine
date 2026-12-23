package com.financeengine.marketdata.internal.price;

import com.financeengine.marketdata.api.PriceAdmin;
import com.financeengine.marketdata.api.PriceReview;
import com.financeengine.marketdata.api.SharePrices;
import java.time.Clock;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PriceProperties.class)
class PriceConfiguration {

    @Bean
    SharePrices sharePrices(JdbcClient jdbc, PriceProperties properties, Clock clock) {
        return new JdbcSharePrices(new PriceStore(jdbc), properties, clock);
    }

    @Bean
    PriceAdmin priceAdmin(JdbcClient jdbc, PlatformTransactionManager transactions, PriceProperties properties,
            Clock clock) {
        return new JdbcPriceAdmin(new PriceStore(jdbc), new TransactionTemplate(transactions), properties, clock,
                new PriceFileReader(List.of(new SimplePriceLayout())));
    }

    @Bean
    PriceReview priceReview(JdbcClient jdbc, PlatformTransactionManager transactions, Clock clock) {
        return new JdbcPriceReview(new PriceStore(jdbc), new TransactionTemplate(transactions), clock);
    }
}
