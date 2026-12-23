package com.financeengine.filings.internal.fetch;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FilingsProperties.class)
class FetchConfiguration {

    @Bean
    Fetcher fetcher(FilingsProperties properties, Clock clock) {
        return new Fetcher(properties, clock);
    }
}
