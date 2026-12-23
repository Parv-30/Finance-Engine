package com.financeengine.marketdata.internal.nav.fetch;

import com.financeengine.marketdata.internal.nav.parse.NavLayout;
import com.financeengine.marketdata.internal.nav.parse.ParsedNavFile;
import com.financeengine.marketdata.internal.nav.store.NavFile;
import java.io.IOException;
import java.time.LocalDate;

/** Where NAVs come from. Another publisher means another implementation and other settings. */
public interface NavSource {

    /** Downloads and stores the latest NAV of each scheme. */
    NavFile fetchLatest() throws IOException, InterruptedException;

    /** Downloads and stores the NAVs dated from {@code from} to {@code to}, both included. */
    NavFile fetchHistory(LocalDate from, LocalDate to) throws IOException, InterruptedException;

    /**
     * Reads a stored file.
     *
     * @param layout {@code LATEST} or {@code HISTORY}, after the method that fetched the file
     * @param path the stored file's {@link NavFile#path()}
     * @throws com.financeengine.engine.api.PermanentStepException if the file is gone or is not
     *         of that layout
     */
    ParsedNavFile read(NavLayout layout, String path) throws IOException;

    /** Whether the source accepts a connection. Sends and downloads nothing. */
    boolean isOnline();
}
