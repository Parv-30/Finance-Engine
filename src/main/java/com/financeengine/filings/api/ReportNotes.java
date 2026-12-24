package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/**
 * Risk notes quoted from a company's own report by a language model and checked by code (RFC
 * 0006). Only the text of the pages the owner picks, from one annual report or results filing, is
 * sent.
 *
 * <p>{@link #preview} and {@link #start} throw {@link DocumentNotFoundException},
 * {@link InvalidNotesException} for the pages and {@link NotesRefusedException} for a document that
 * may not be sent.
 */
public interface ReportNotes {

    /** The exact text that would be sent. Nothing is sent. */
    NotesPreview preview(UUID documentId, List<Integer> pages);

    /**
     * Starts asking for notes on the previewed text, and gives the run's id.
     *
     * @param contentHash the one of the preview the owner confirmed
     * @throws NotesChangedException if the text is no longer the one previewed
     * @throws NotesRefusedException also while the model is off or not set up
     */
    UUID start(UUID documentId, List<Integer> pages, String contentHash);

    /** Newest first. An unknown company throws {@link CompanyNotFoundException}. */
    List<ReportNote> notes(UUID companyId);
}
