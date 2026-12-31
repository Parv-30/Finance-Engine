package com.financeengine.marketdata.internal.nav.profile;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class ProfileConfiguration {

    @Bean
    ReadingProfiles readingProfiles(JdbcClient jdbc, Clock clock) {
        return new JdbcReadingProfiles(jdbc, clock);
    }
}
