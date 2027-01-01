package com.financeengine.interests.internal.activity;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class ActivityConfiguration {

    @Bean
    ActivityStore activityStore(JdbcClient jdbc) {
        return new JdbcActivityStore(jdbc);
    }
}
