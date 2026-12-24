package com.financeengine.web.internal.analysis;

import com.financeengine.filings.api.NotesPreview;
import com.financeengine.filings.api.ReportNote;
import com.financeengine.filings.api.ReportNotes;
import com.financeengine.filings.api.SiteVerdict;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Remembers what it was asked, and answers with made-up results. */
class StandInReportNotes implements ReportNotes {

    static final UUID DOCUMENT = UUID.fromString("00000000-0000-0000-0000-000000000003");
    static final UUID COMPANY = UUID.fromString("00000000-0000-0000-0000-000000000004");
    static final UUID NOTE = UUID.fromString("00000000-0000-0000-0000-000000000005");
    static final UUID RUN = UUID.fromString("00000000-0000-0000-0000-000000000006");
    static final String HASH = "cd".repeat(32);

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;

    @Override
    public NotesPreview preview(UUID documentId, List<Integer> pages) {
        take(documentId, pages);
        return new NotesPreview(documentId, pages, "Quote the risks.", "=== page 3 ===\nA made-up risk.\n", HASH,
                SiteVerdict.UNCLEAR, "Made-up terms.");
    }

    @Override
    public UUID start(UUID documentId, List<Integer> pages, String contentHash) {
        take(documentId, pages, contentHash);
        return RUN;
    }

    @Override
    public List<ReportNote> notes(UUID companyId) {
        take(companyId);
        return List.of(new ReportNote(NOTE, DOCUMENT, "Debt", "The made-up debt may rise.", 3,
                "Debt may rise.", "made-up-model", "1", Instant.parse("2026-06-30T10:15:30Z"), 2));
    }

    private void take(Object... values) {
        if (failure != null) {
            throw failure;
        }
        received.addAll(List.of(values));
    }
}
