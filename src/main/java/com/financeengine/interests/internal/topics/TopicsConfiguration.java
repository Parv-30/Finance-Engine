package com.financeengine.interests.internal.topics;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.engine.api.EventPublisher;
import com.financeengine.filings.api.Companies;
import com.financeengine.marketdata.api.FundCatalogue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class TopicsConfiguration {

    @Bean
    TopicCatalogue topicCatalogue() {
        return TopicCatalogue.load();
    }

    @Bean
    CompanyTopicService companyTopicService(Companies companies, TopicCatalogue catalogue, JdbcClient jdbc,
            EventPublisher events, PlatformTransactionManager transactions) {
        return new CompanyTopicService(companies, catalogue, SeedTags.load(catalogue),
                new JdbcCompanyTagStore(jdbc), events, new TransactionTemplate(transactions));
    }

    @Bean
    ItemTopics itemTopics(CompanyTopicService companies, TopicCatalogue catalogue, FundCatalogue funds) {
        return new ItemTopics(companies, new FundTopics(catalogue), funds);
    }

    @Bean
    HintMatcher hintMatcher(TopicCatalogue catalogue, LanguageModel model,
            @Value("${finance.interests.model-hint-enabled:false}") boolean modelOn) {
        return new HintMatcher(catalogue, model, modelOn);
    }
}
