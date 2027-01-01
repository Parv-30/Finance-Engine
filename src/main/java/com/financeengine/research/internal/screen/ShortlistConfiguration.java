package com.financeengine.research.internal.screen;

import com.financeengine.engine.api.EventPublisher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Financials;
import com.financeengine.filings.api.StatementReview;
import com.financeengine.marketdata.api.SharePrices;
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

    @Bean
    CompanyFacts storedCompanyFacts(Financials financials, StatementReview statements,
            SharePrices prices) {
        return new StoredCompanyFacts(financials, statements, prices);
    }

    /** One bean for both interfaces. */
    @Bean
    ShortlistService shortlistService(Companies companies, CompanyFacts facts,
            ResearchProperties properties, JdbcClient jdbc, JsonMapper json,
            PlatformTransactionManager transactions, EventPublisher events,
            Clock clock) {
        StaleLimits limits =
                new StaleLimits(properties.staleMonths(), properties.stalePriceDays());
        Scorecard card = Scorecard.current();
        return new ShortlistService(companies, Optional.of(new Screener(card, limits, facts)),
                new ShortlistStore(jdbc, json), new TransactionTemplate(transactions), events,
                clock);
    }
}
