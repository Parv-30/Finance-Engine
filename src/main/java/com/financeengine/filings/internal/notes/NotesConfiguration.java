package com.financeengine.filings.internal.notes;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.WorkflowDefinition;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.SiteRegister;
import com.financeengine.filings.internal.document.DocumentStore;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
class NotesConfiguration {

    @Bean
    NoteStore noteStore(JdbcClient jdbc) {
        return new JdbcNoteStore(jdbc);
    }

    @Bean
    ReportPages reportPages(DocumentStore documentStore, Documents documents, Companies companies, Clock clock) {
        return new ReportPages(documentStore, documents, companies, clock);
    }

    @Bean
    WorkflowDefinition riskNotesWorkflow(ReportPages pages, NoteStore store, LanguageModel model, Clock clock) {
        return new NotesWorkflow(pages, store, model, clock).definition();
    }

    // The launcher needs every workflow, and this needs the launcher: hence two beans apart.
    @Bean
    OwnerNotes reportNotes(ReportPages pages, NoteStore store, Companies companies, SiteRegister sites,
            LanguageModel model, WorkflowLauncher launcher, EngineRuns runs) {
        return new OwnerNotes(pages, store, companies, sites, model, launcher, runs);
    }
}
