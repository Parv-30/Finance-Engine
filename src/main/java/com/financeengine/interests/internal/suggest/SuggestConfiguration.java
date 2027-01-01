package com.financeengine.interests.internal.suggest;

import com.financeengine.interests.api.Suggestions;
import com.financeengine.interests.internal.topics.ItemTopics;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import com.financeengine.research.api.FundRankings;
import java.util.Optional;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class SuggestConfiguration {

    @Bean
    Suggestions suggestions(ItemTopics items, TopicCatalogue catalogue, JdbcClient jdbc, FundRankings rankings,
            Optional<GraphPaths> graph) {
        return new SuggestionService(items::companies, items::funds, catalogue, new JdbcSuggestStore(jdbc),
                rankings, graph);
    }
}
