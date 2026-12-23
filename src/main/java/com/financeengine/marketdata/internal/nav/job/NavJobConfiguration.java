package com.financeengine.marketdata.internal.nav.job;

import com.financeengine.engine.api.EventHandler;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.marketdata.api.NavJobs;
import com.financeengine.marketdata.internal.nav.fetch.NavSource;
import com.financeengine.marketdata.internal.nav.store.NavLoader;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
class NavJobConfiguration {

    // The definition must not need the launcher, which itself needs every definition.
    @Bean
    WorkflowDefinition navReloadWorkflow(NavSource source, NavLoader loader, JdbcClient jdbc) {
        return new NavReloadWorkflow(source, loader, new JobTables(jdbc)).definition();
    }

    @Bean
    NavJobs navJobs(JdbcClient jdbc, WorkflowLauncher launcher, PlatformTransactionManager transactions,
            Clock clock) {
        return new JdbcNavJobs(new JobTables(jdbc), launcher, transactions, clock);
    }

    @Bean
    EventHandler navJobAdvanced(JdbcClient jdbc, WorkflowLauncher launcher,
            PlatformTransactionManager transactions) {
        return new NavJobAdvancedHandler(new JobTables(jdbc), launcher, transactions);
    }
}
