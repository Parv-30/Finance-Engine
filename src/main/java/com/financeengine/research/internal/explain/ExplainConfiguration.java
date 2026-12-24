package com.financeengine.research.internal.explain;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Companies;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.internal.screen.CompanyFacts;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class ExplainConfiguration {

    @Bean
    ExplanationStore explanationStore(JdbcClient jdbc) {
        return new JdbcExplanationStore(jdbc);
    }

    @Bean
    CompanyReport companyReport(Companies companies, CompanyScores scores, CompanyFacts facts) {
        return new CompanyReport(companies, scores, facts);
    }

    @Bean
    WorkflowDefinition explainWorkflow(CompanyReport report, ExplanationStore store,
            LanguageModel model, Clock clock) {
        return new ExplainWorkflow(report, store, model, clock).definition();
    }

    // The launcher needs every workflow, and this needs the launcher: hence two beans apart.
    @Bean
    ExplanationService explanations(CompanyReport report, ExplanationStore store,
            LanguageModel model, WorkflowLauncher launcher, EngineRuns runs, Clock clock) {
        return new ExplanationService(report, store, model, launcher, runs, clock);
    }
}
