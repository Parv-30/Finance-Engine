package com.financeengine.filings.api;

import java.util.List;

/** What the owner enters for a company. The symbol and the note are optional. */
public record CompanyDraft(String name, Industry industry, ListingStatus status, String symbol, String note,
        List<CompanyIsin> isins) {
}
