package com.financeengine.filings.api;

import java.util.List;

/** What one scan of the inbox found. */
public record InboxReport(int added, int alreadyStored, List<Refused> refused) {

    public record Refused(String file, String reason) {
    }
}
