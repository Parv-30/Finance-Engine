package com.financeengine.research.internal.screen;

import com.financeengine.filings.api.Companies;
import com.financeengine.research.internal.calc.Scorecard;
import com.financeengine.research.internal.calc.StaleLimits;
import java.time.Clock;
import java.util.Optional;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ResearchProperties.class)
class ShortlistConfiguration {

    /** One bean for both interfaces. No {@link CompanyFacts} exists yet outside tests. */
    @Bean
    ShortlistService shortlistService(Companies companies, Optional<CompanyFacts> facts,
            ResearchProperties properties, JdbcClient jdbc, JsonMapper json,
            PlatformTransactionManager transactions, Clock clock) {
        StaleLimits limits =
                new StaleLimits(properties.staleMonths(), properties.stalePriceDays());
        Scorecard card = Scorecard.current();
        return new ShortlistService(companies,
                facts.map(source -> new Screener(card, limits, source)),
                new ShortlistStore(jdbc, json), new TransactionTemplate(transactions), clock);
    }
}
