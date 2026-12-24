package com.financeengine.filings.internal.document;

import com.financeengine.filings.api.Companies;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DocumentProperties.class)
class DocumentConfiguration {

    @Bean
    DocumentFiles documentFiles(DocumentProperties properties, Clock clock) {
        return new DocumentFiles(properties.dataDir(), properties.maxBytes(), clock);
    }

    @Bean
    DocumentStore documentStore(JdbcClient jdbc) {
        return new JdbcDocumentStore(jdbc);
    }

    @Bean
    OwnerDocuments documents(Companies companies, DocumentStore store, DocumentFiles files,
            ApprovedHosts approvedHosts, Clock clock) {
        return new OwnerDocuments(companies, store, files, approvedHosts, clock);
    }
}
