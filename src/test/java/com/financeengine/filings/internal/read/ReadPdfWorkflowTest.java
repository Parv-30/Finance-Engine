package com.financeengine.filings.internal.read;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.financeengine.engine.api.StepContext;
import com.financeengine.engine.api.StepDefinition;
import com.financeengine.engine.api.StepResult;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.internal.document.DocumentStore;
import com.financeengine.filings.internal.statement.PdfStatements;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReadPdfWorkflowTest {

    private final ReadStore store = mock(ReadStore.class);
    private final DocumentStore documentStore = mock(DocumentStore.class);
    private final Documents documents = mock(Documents.class);
    private final Companies companies = mock(Companies.class);
    private final PdfStatements statements = mock(PdfStatements.class);

    // The general workflow request starts any workflow with an empty input.
    @Test
    void aRunThatNamesNoReadDoesNothing() throws Exception {
        List<StepDefinition> steps = new ReadPdfWorkflow(store, documentStore, documents, companies, statements,
                null, Clock.systemUTC()).definition().steps();
        String input = "{}";

        for (StepDefinition step : steps) {
            StepResult result = step.handler().execute(new StepContext(UUID.randomUUID(), step.name(), 1, "k", input));
            result.writes().run();
            input = result.outputJson();
        }

        verifyNoInteractions(store, documentStore, documents, companies, statements);
    }
}
