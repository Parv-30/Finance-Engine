package com.financeengine.filings.internal.notes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.ai.api.ModelReply;
import com.financeengine.ai.api.ModelState;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.filings.api.CompanyAdmin;
import com.financeengine.filings.api.CompanyDraft;
import com.financeengine.filings.api.CompanyIsin;
import com.financeengine.filings.api.DocumentKind;
import com.financeengine.filings.api.DocumentUpdate;
import com.financeengine.filings.api.Documents;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.filings.api.ReportNote;
import com.financeengine.filings.api.ReportNotes;
import com.financeengine.support.DatabaseTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** The risk notes workflow run by the engine and stored, with a stand-in for the model. */
@DatabaseTest
@DirtiesContext
class ReportNotesIT {

    @TempDir
    private static Path data;

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("finance.filings.data-dir", data::toString);
        registry.add("finance.engine.workers.enabled", () -> "true");
        registry.add("finance.engine.workers.poll", () -> "20ms");
    }

    @MockitoBean
    private LanguageModel model;

    @Autowired
    private ReportNotes notes;

    @Autowired
    private CompanyAdmin companies;

    @Autowired
    private Documents documents;

    @Autowired
    private EngineRuns runs;

    @Test
    void aConfirmedRequestStoresItsNotesOnce() throws Exception {
        UUID company = companies.add(new CompanyDraft("Made Up Paints Limited", Industry.GENERAL,
                ListingStatus.LISTED, null, null, List.of(new CompanyIsin("XX0000000001", null)))).id();
        Path inbox = Files.createDirectories(data.resolve("inbox"));
        NotesPdf.save(inbox.resolve("XX0000000001 report.pdf"),
                List.of("Made Up Paints Limited.", "Raw material prices remain volatile."));
        documents.scanInbox();
        UUID document = documents.documents(company, 10).getFirst().id();
        documents.update(document, new DocumentUpdate(DocumentKind.ANNUAL_REPORT, null, null));
        when(model.state()).thenReturn(new ModelState(true, "made-model", 0, 100, null));
        when(model.ask(any())).thenReturn(new ModelReply("""
                {"notes":[{"topic":"Input prices","quote":"Raw material prices remain volatile.",
                "page":1,"summary":"Input prices move a lot."},
                {"topic":"Debt","quote":"The debt of the company may rise.",
                "page":1,"summary":"Debt may rise."}]}""", "made-model", false));
        String hash = notes.preview(document, List.of(1)).contentHash();

        UUID run = notes.start(document, List.of(1), hash);
        finished(run);
        assertThat(notes.start(document, List.of(1), hash)).isEqualTo(run);

        assertThat(notes.notes(company)).singleElement().satisfies(note -> {
            assertThat(note.documentId()).isEqualTo(document);
            assertThat(note.page()).isEqualTo(1);
            assertThat(note.quote()).isEqualTo("Raw material prices remain volatile.");
        });
        ReportNote stored = notes.notes(company).getFirst();
        assertThat(stored.topic()).isEqualTo("Input prices");
        assertThat(stored.dropped()).isEqualTo(1);
        verify(model, times(1)).ask(any());
    }

    private void finished(UUID run) throws InterruptedException {
        long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (runs.run(run).orElseThrow().run().status() != RunStatus.SUCCEEDED) {
            assertThat(System.nanoTime()).as("the run finished").isLessThan(end);
            Thread.sleep(20);
        }
    }
}
