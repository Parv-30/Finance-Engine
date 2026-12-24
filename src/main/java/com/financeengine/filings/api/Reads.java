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
 * {@link ReadNotFoundException} and a value that is not acceptable {@link InvalidReadException}.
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
}
