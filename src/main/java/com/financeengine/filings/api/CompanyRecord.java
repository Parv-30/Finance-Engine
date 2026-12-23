package com.financeengine.filings.api;

import java.util.List;
import java.util.UUID;

/** A company as the owner keeps it. The symbol and the note may be null. */
public record CompanyRecord(UUID id, String name, Industry industry, ListingStatus status, String symbol,
        String note, List<CompanyIsin> isins) {
}
