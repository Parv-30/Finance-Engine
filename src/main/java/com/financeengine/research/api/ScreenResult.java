package com.financeengine.research.api;

import java.time.LocalDate;
import java.util.List;

/**
 * Every listed company in one list.
 *
 * @param passed best overall score first, then by name
 * @param failed by name
 * @param notJudged by name: a needed value is unknown, or the company is an insurer
 */
public record ScreenResult(LocalDate asOf, String scorecardVersion, ScreenRules rules,
        List<ScreenEntry> passed, List<ScreenEntry> failed, List<ScreenEntry> notJudged) {

    public ScreenResult {
        passed = List.copyOf(passed);
        failed = List.copyOf(failed);
        notJudged = List.copyOf(notJudged);
    }
}
