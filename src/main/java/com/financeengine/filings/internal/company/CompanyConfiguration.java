package com.financeengine.filings.internal.company;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class CompanyConfiguration {

    /** One bean for both interfaces. */
    @Bean
    JdbcCompanies companies(JdbcClient jdbc, PlatformTransactionManager transactions) {
        return new JdbcCompanies(new CompanyStore(jdbc), new TransactionTemplate(transactions));
    }
}
