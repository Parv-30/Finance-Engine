package com.financeengine.web.internal.research;

import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenReason;
import com.financeengine.research.api.ScreenResult;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** A screen as sent. */
record ScreenResponse(LocalDate asOf, String scorecardVersion, RulesResponse rules,
        List<Entry> passed, List<Entry> failed, List<Entry> notJudged) {

    record Entry(UUID companyId, String companyName, List<Reason> reasons,
            CompanyScoreResponse score) {
    }

    record Reason(ScreenReason.Kind kind, Component component, CompanyWarning warning) {
    }

    static ScreenResponse of(ScreenResult result) {
        return new ScreenResponse(result.asOf(), result.scorecardVersion(),
                RulesResponse.of(result.rules()), entries(result.passed()),
                entries(result.failed()), entries(result.notJudged()));
    }

    private static List<Entry> entries(List<ScreenEntry> entries) {
        return entries.stream()
                .map(entry -> new Entry(entry.companyId(), entry.companyName(),
                        entry.reasons().stream()
                                .map(reason -> new Reason(reason.kind(),
                                        reason.component().orElse(null),
                                        reason.warning().orElse(null)))
                                .toList(),
                        CompanyScoreResponse.of(entry.score())))
                .toList();
    }
}
