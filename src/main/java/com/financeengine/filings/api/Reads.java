package com.financeengine.filings.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Reading a statement from a stored PDF by code, without any AI (RFC 0006). Only the owner starts a
 * read, and one may be unfinished at a time. A statement read this way is held for the owner unless
 * automatic acceptance is switched on and its conditions are met, and
 * none is made where an XBRL or sheet statement is already accepted.
 *
 * <p>A document that is not there throws {@link DocumentNotFoundException}, a read that is not there
 * {@link ReadNotFoundException}, a page that is not there {@link PageNotFoundException} and a value that is not acceptable {@link InvalidReadException}.
 */
public interface Reads {

    /**
     * @param pages of the statements; null to have them found by their headings
     * @throws ReadConflictException if the document is not a stored PDF or a read is unfinished
     */
    ReadStarted start(UUID documentId, LocalDate periodEnd, Basis basis, ReadPages pages);

    /** Newest first, at most {@code limit}. */
    List<ReadRecord> reads(int limit);

    ReadDetail read(UUID id);

    /**
     * What a held reading read, as CSV in the sheet format, for the owner to correct and import. An
     * item with a doubt of its own is left out.
     *
     * @throws ReadConflictException if the read's status is not HELD, a doubt is not about single
     *         figures, a statement of its year and basis is rejected, or there is no figure to give
     */
    String sheet(UUID readId);

    /**
     * A page of a stored PDF drawn by the application, as PNG.
     *
     * @param page from 1
     * @throws ReadConflictException if the document is not a stored PDF or the file is refused
     */
    byte[] pageImage(UUID documentId, int page);
}
