package com.financeengine.web.internal.marketdata;

import com.financeengine.marketdata.api.NavSummary;
import java.time.LocalDate;

record NavSummaryResponse(LocalDate coveredThrough, LocalDate latestNavDate, long schemes, long navRows,
        long heldRows) {

    static NavSummaryResponse of(NavSummary summary) {
        return new NavSummaryResponse(summary.coveredThrough().orElse(null), summary.latestNavDate().orElse(null),
                summary.schemes(), summary.navRows(), summary.heldRows());
    }
}
