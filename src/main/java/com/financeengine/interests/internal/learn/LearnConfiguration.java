package com.financeengine.interests.internal.learn;

import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.EventPublisher;
import com.financeengine.filings.api.Companies;
import com.financeengine.interests.api.Interests;
import com.financeengine.interests.internal.activity.ActivityStore;
import com.financeengine.interests.internal.topics.HintMatcher;
import com.financeengine.interests.internal.topics.ItemTopics;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.research.api.Shortlists;
import java.time.Clock;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class LearnConfiguration {

    @Bean
    Strengths strengths(ActivityStore store, ItemTopics items, TopicCatalogue catalogue, Clock clock,
            @Value("${finance.interests.half-life-days:45}") int halfLifeDays) {
        return new Strengths(store,
                () -> Stream.concat(items.companies().stream(), items.funds().stream()).toList(),
                catalogue, clock, halfLifeDays);
    }

    @Bean
    Interests interests(ActivityStore store, Strengths strengths, HintMatcher matcher, TopicCatalogue catalogue,
            Companies companies, FundCatalogue funds, EventPublisher events,
            PlatformTransactionManager transactions, Clock clock, ObjectProvider<GraphStatusSource> graph) {
        return new InterestService(store, strengths, matcher, catalogue, companies, funds, events,
                new TransactionTemplate(transactions), clock, () -> Optional.ofNullable(graph.getIfAvailable()));
    }

    @Bean
    EventHandler interestsLearn(ActivityStore store, Strengths strengths, PlatformTransactionManager transactions,
            Clock clock) {
        return new LearnHandler(store, strengths, new TransactionTemplate(transactions), clock);
    }

    @Bean
    EventHandler interestsShortlisted(ActivityStore store, Shortlists shortlists, EventPublisher events,
            PlatformTransactionManager transactions) {
        return new ShortlistedHandler(store, shortlists, events, new TransactionTemplate(transactions));
    }
}
