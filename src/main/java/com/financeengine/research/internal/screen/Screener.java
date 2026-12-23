package com.financeengine.research.internal.screen;

import com.financeengine.filings.api.Company;
import com.financeengine.filings.api.ListingStatus;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.internal.calc.Scorecard;
import com.financeengine.research.internal.calc.StaleLimits;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Puts every listed company into one of three lists. */
class Screener {

    private static final Comparator<ScreenEntry> BY_NAME =
            Comparator.comparing(ScreenEntry::companyName).thenComparing(ScreenEntry::companyId);

    private final String scorecardVersion;
    private final CompanyScorer scorer;

    Screener(Scorecard card, StaleLimits limits, CompanyFacts source) {
        scorecardVersion = card.version();
        scorer = new CompanyScorer(card, limits, source);
    }

    CompanyScorer scorer() {
        return scorer;
    }

    private record Judged(ScreenEntry entry, BigDecimal exactOverall) {
    }

    ScreenResult screen(List<Company> companies, ScreenRules rules, LocalDate asOf) {
        Map<Judgement.Outcome, List<Judged>> lists = new EnumMap<>(Judgement.Outcome.class);
        for (Judgement.Outcome outcome : Judgement.Outcome.values()) {
            lists.put(outcome, new ArrayList<>());
        }
        for (Company company : companies) {
            if (company.status() == ListingStatus.LISTED) {
                Assessment assessment = scorer.assess(company, asOf);
                Judgement.Verdict verdict = Judgement.of(assessment, rules);
                ScreenEntry entry = new ScreenEntry(company.id(), company.name(),
                        verdict.reasons(), assessment.shown());
                lists.get(verdict.outcome()).add(
                        new Judged(entry, assessment.exact().overall().orElse(null)));
            }
        }
        // every passed company has an overall score
        Comparator<Judged> best = Comparator.comparing(Judged::exactOverall,
                Comparator.<BigDecimal>reverseOrder());
        return new ScreenResult(asOf, scorecardVersion, rules,
                entries(lists.get(Judgement.Outcome.PASSED),
                        best.thenComparing(Judged::entry, BY_NAME)),
                entries(lists.get(Judgement.Outcome.FAILED),
                        Comparator.comparing(Judged::entry, BY_NAME)),
                entries(lists.get(Judgement.Outcome.NOT_JUDGED),
                        Comparator.comparing(Judged::entry, BY_NAME)));
    }

    private static List<ScreenEntry> entries(List<Judged> judged, Comparator<Judged> order) {
        return judged.stream().sorted(order).map(Judged::entry).toList();
    }
}
