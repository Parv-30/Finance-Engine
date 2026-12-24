package com.financeengine.filings.internal.notes;

import com.financeengine.filings.api.ReportNote;
import java.util.List;
import java.util.UUID;

/** The stored notes. Saving the same quote of a page again changes nothing. */
interface NoteStore {

    void save(List<ReportNote> notes);

    /** Newest first. */
    List<ReportNote> notes(UUID companyId);
}
