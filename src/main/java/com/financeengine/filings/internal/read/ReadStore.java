package com.financeengine.filings.internal.read;

import com.financeengine.filings.api.ReadLine;
import com.financeengine.filings.api.ReadPages;
import com.financeengine.filings.api.ReadRecord;
import com.financeengine.filings.api.ReadStatus;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The read and line rows of the filings schema. */
interface ReadStore {

    void insert(ReadRecord read);

    void run(UUID readId, UUID runId);

    Optional<ReadRecord> read(UUID id);

    /** Newest first. */
    List<ReadRecord> reads(int limit);

    Optional<ReadRecord> unfinished();

    List<ReadLine> lines(UUID readId);

    /** Locks the read until the transaction ends; false if it is finished. */
    boolean lockUnfinished(UUID readId);

    /** Takes the place of any lines stored before. */
    void saveLines(UUID readId, List<ReadLine> lines);

    void update(UUID readId, ReadStatus status, ReadPages pages, String readerVersion, List<String> problems);
}
