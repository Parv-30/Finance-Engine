package com.financeengine.web.internal.filings;

import com.financeengine.filings.api.CompanyRecord;
import com.financeengine.filings.api.Industry;
import com.financeengine.filings.api.ListingStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A company as version 1 sends it. */
record CompanyResponse(UUID id, String name, Industry industry, ListingStatus status, String symbol, String note,
        List<Isin> isins) {

    record Isin(String isin, LocalDate fromDate) {
    }

    static CompanyResponse of(CompanyRecord company) {
        return new CompanyResponse(company.id(), company.name(), company.industry(), company.status(),
                company.symbol(), company.note(),
                company.isins().stream().map(entry -> new Isin(entry.isin(), entry.fromDate())).toList());
    }
}
