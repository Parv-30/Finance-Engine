package com.financeengine.filings.api;

import java.util.List;

/**
 * What one import of the sheets found. The counts are of statements.
 *
 * @param added accepted
 * @param unchanged already stored with the same values
 * @param held stored for the owner to decide
 * @param rejected files of which nothing was stored
 */
public record SheetImportReport(int added, int unchanged, int held, List<Rejected> rejected) {

    public record Rejected(String file, List<String> problems) {
    }
}
