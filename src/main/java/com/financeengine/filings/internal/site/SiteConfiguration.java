package com.financeengine.filings.internal.site;

import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.internal.document.ApprovedHosts;
import com.financeengine.filings.internal.document.DocumentFiles;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.fetch.Fetcher;
import java.time.Clock;
import java.util.Set;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class SiteConfiguration {

    @Bean
    SiteStore siteStore(JdbcClient jdbc) {
        return new JdbcSiteStore(jdbc);
    }

    @Bean
    ApprovedHosts approvedHosts(SiteStore store) {
        return companyId -> store.site(companyId).map(SitePermits::hosts).orElse(Set.of());
    }

    @Bean
    WorkflowDefinition collectSiteWorkflow(Fetcher fetcher, SiteStore sites, DocumentStore documents,
            DocumentFiles files, PlatformTransactionManager transactions, Clock clock) {
        return new CollectSiteWorkflow(fetcher, sites, documents, files, new TransactionTemplate(transactions), clock)
                .definition();
    }

    // The launcher needs every workflow, and this needs the launcher: hence two beans apart.
    @Bean
    OwnerSiteRegister siteRegister(Companies companies, SiteStore store, Fetcher fetcher, WorkflowLauncher launcher,
            PlatformTransactionManager transactions, Clock clock) {
        return new OwnerSiteRegister(companies, store, fetcher, launcher, new TransactionTemplate(transactions),
                clock);
    }
}
