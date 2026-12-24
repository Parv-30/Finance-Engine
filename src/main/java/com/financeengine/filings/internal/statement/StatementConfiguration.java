package com.financeengine.filings.internal.statement;

import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.Documents;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class StatementConfiguration {

    @Bean
    StatementStore statementStore(JdbcClient jdbc) {
        return new JdbcStatementStore(jdbc);
    }

    /** One bean for both interfaces. */
    @Bean
    Statements statements(StatementStore store, Acceptance acceptance, Companies companies, CompanyAdmin register,
            Documents documents,
            @Value("${finance.filings.data-dir:data/filings}") String dataDir,
            PlatformTransactionManager transactions, Clock clock) {
        return new Statements(store, companies, register, documents, Path.of(dataDir),
                new TransactionTemplate(transactions), acceptance, clock);
    }
}
