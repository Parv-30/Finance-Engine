package com.financeengine.filings.internal.notes;

import com.financeengine.ai.api.LanguageModel;
import com.financeengine.engine.api.EngineRuns;
import com.financeengine.engine.api.RunStatus;
import com.financeengine.engine.api.WorkflowLauncher;
import com.financeengine.filings.api.Companies;
import com.financeengine.filings.api.CompanyNotFoundException;
import com.financeengine.filings.api.NotesChangedException;
import com.financeengine.filings.api.NotesPreview;
import com.financeengine.filings.api.NotesRefusedException;
import com.financeengine.filings.api.ReportNote;
import com.financeengine.filings.api.ReportNotes;
import com.financeengine.filings.api.Site;
import com.financeengine.filings.api.SiteRegister;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

class OwnerNotes implements ReportNotes {

    private final ReportPages pages;
    private final NoteStore store;
    private final Companies companies;
    private final SiteRegister sites;
    private final LanguageModel model;
    private final WorkflowLauncher launcher;
    private final EngineRuns runs;

    OwnerNotes(ReportPages pages, NoteStore store, Companies companies, SiteRegister sites,
            LanguageModel model, WorkflowLauncher launcher, EngineRuns runs) {
        this.pages = pages;
        this.store = store;
        this.companies = companies;
        this.sites = sites;
        this.model = model;
        this.launcher = launcher;
        this.runs = runs;
    }

    @Override
    public NotesPreview preview(UUID documentId, List<Integer> numbers) {
        ReportPages.Picked picked = pages.of(documentId, numbers);
        Optional<Site> site = sites.site(picked.companyId());
        return new NotesPreview(documentId, picked.pages(), NotesWorkflow.INSTRUCTIONS,
                picked.text(), picked.hash(),
                site.map(Site::verdict).orElse(null), site.map(Site::termsNote).orElse(null));
    }

    /**
     * One run for one text, so pressing twice asks once. A failed one is tried again; a rejected
     * reply was discarded, so the model is then asked afresh.
     */
    @Override
    public UUID start(UUID documentId, List<Integer> numbers, String contentHash) {
        ReportPages.Picked picked = pages.of(documentId, numbers);
        if (!picked.hash().equals(contentHash)) {
            throw new NotesChangedException();
        }
        if (!model.state().configured()) {
            throw new NotesRefusedException("The model is off or not set up");
        }
        UUID runId = launcher.start(NotesWorkflow.NAME,
                documentId + ":" + contentHash + ":" + ReportPages.PROMPT_VERSION,
                NotesWorkflow.input(documentId, picked.pages(), contentHash));
        boolean failed = runs.run(runId)
                .filter(found -> found.run().status() == RunStatus.FAILED).isPresent();
        if (failed) {
            runs.retry(runId);
        }
        return runId;
    }

    @Override
    public List<ReportNote> notes(UUID companyId) {
        companies.company(companyId).orElseThrow(() -> new CompanyNotFoundException(companyId));
        return store.notes(companyId);
    }
}
