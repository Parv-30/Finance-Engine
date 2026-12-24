package com.financeengine.web.internal.research;

import com.financeengine.research.api.ShortlistSummary;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

record ShortlistSummaryResponse(UUID id, String name, LocalDate asOf, String scorecardVersion,
        Instant createdAt) {

    static ShortlistSummaryResponse of(ShortlistSummary shortlist) {
        return new ShortlistSummaryResponse(shortlist.id(), shortlist.name(), shortlist.asOf(),
                shortlist.scorecardVersion(), shortlist.createdAt());
    }
}
