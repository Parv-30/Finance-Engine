package com.financeengine.ai.internal;

import com.financeengine.ai.api.LanguageModel;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(AiProperties.class)
class AiConfiguration {

    @Bean
    LanguageModel languageModel(AiProperties properties, JdbcClient jdbc,
            PlatformTransactionManager transactions, Clock clock) {
        // Only tests, which build the model themselves, may stand a local server in for the service.
        if (properties.configured() && properties.sendsToThisComputer()) {
            throw new IllegalArgumentException("finance.ai.base-url must be the service, not this computer");
        }
        return new GuardedLanguageModel(properties, new JdbcCallStore(jdbc, transactions),
                new ChatClient(properties), clock);
    }
}
