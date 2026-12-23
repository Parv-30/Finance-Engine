package com.financeengine.marketdata.internal.nav.job;

import java.time.LocalDate;
import java.time.ZoneId;

/** Made-up headings, spaced as the history layout spaces them, and the date a backfill goes back to. */
final class DirectGrowthFixtures {

    static final String EQUITY = "Open Ended Schemes ( Equity Scheme - Large Cap Fund )";
    static final String ETF = "Open Ended Schemes ( Exchange Traded Funds (ETFs) - Gold ETF )";

    private DirectGrowthFixtures() {
    }

    /** Five years and 14 days before today. */
    static LocalDate target() {
        return LocalDate.now(ZoneId.of("Asia/Kolkata")).minusYears(5).minusDays(14);
    }
}
