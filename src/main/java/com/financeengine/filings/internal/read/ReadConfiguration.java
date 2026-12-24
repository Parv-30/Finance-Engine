package com.financeengine.filings.internal.read;

import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.extract.ReaderRules;
import com.financeengine.filings.internal.extract.StatementReader;
import com.financeengine.filings.internal.statement.PdfStatements;
import com.financeengine.filings.internal.statement.StatementStore;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
class ReadConfiguration {

    @Bean
    ReadStore readStore(JdbcClient jdbc) {
        return new JdbcReadStore(jdbc);
    }

    @Bean
    WorkflowDefinition readPdfWorkflow(ReadStore store, DocumentStore documentStore, Documents documents,
            Companies companies, PdfStatements statements, Clock clock) {
        return new ReadPdfWorkflow(store, documentStore, documents, companies, statements,
                new StatementReader(ReaderRules.load()), clock).definition();
    }

    // The launcher needs every workflow, and this needs the launcher: hence two beans apart.
    @Bean
    OwnerReads reads(ReadStore store, DocumentStore documentStore, Documents documents, Companies companies,
            WorkflowLauncher launcher, EngineRuns runs, StatementStore statements,
            PlatformTransactionManager transactions, Clock clock) {
        return new OwnerReads(store, documentStore, documents, companies, launcher, runs, statements,
                new TransactionTemplate(transactions), clock);
    }
}
