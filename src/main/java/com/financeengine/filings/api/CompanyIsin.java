package com.financeengine.filings.api;

import java.time.LocalDate;

/** The date is the first one the company had this ISIN, or null if not recorded. */
public record CompanyIsin(String isin, LocalDate fromDate) {
}
