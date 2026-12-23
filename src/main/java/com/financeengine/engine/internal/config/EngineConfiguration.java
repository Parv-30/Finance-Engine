package com.financeengine.engine.internal.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({SchedulerProperties.class, WorkerProperties.class, LeaseProperties.class,
        EngineProperties.class, RelayProperties.class})
public class EngineConfiguration {
}
