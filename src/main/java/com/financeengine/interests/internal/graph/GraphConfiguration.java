package com.financeengine.interests.internal.graph;

import com.financeengine.interests.internal.topics.ItemTopics;
import com.financeengine.interests.internal.topics.TopicCatalogue;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class GraphConfiguration {

    @Bean
    SuggestionGraph suggestionGraph(@Value("${finance.interests.graph.enabled:false}") boolean enabled,
            @Value("${finance.interests.graph.uri:bolt://127.0.0.1:7687}") String uri,
            @Value("${finance.interests.graph.password:}") String password,
            TopicCatalogue catalogue, ItemTopics items, JdbcClient jdbc, Clock clock) {
        if (!enabled || password.isBlank()) {
            return new OffGraph();
        }
        return new GraphSync(Neo4jGraphStore.connect(uri, password), revision(jdbc),
                () -> GraphContent.of(catalogue, items.companies(), items.funds(), strengths(jdbc)), clock);
    }

    @Bean
    GraphLoop graphLoop(SuggestionGraph graph) {
        return new GraphLoop(graph);
    }

    /** 0 until the first change. */
    private static LongSupplier revision(JdbcClient jdbc) {
        return () -> jdbc.sql("select revision from interests.state")
                .query(Long.class)
                .optional()
                .orElse(0L);
    }

    private static Map<String, BigDecimal> strengths(JdbcClient jdbc) {
        Map<String, BigDecimal> strengths = new HashMap<>();
        jdbc.sql("select topic, strength from interests.interest")
                .query(row -> {
                    strengths.put(row.getString("topic"), row.getBigDecimal("strength"));
                });
        return strengths;
    }
}
