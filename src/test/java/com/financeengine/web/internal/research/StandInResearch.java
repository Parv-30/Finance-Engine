package com.financeengine.web.internal.research;

import com.financeengine.filings.api.Industry;
import com.financeengine.research.api.CompanyScore;
import com.financeengine.research.api.CompanyScores;
import com.financeengine.research.api.CompanyWarning;
import com.financeengine.research.api.Component;
import com.financeengine.research.api.FiguresBasis;
import com.financeengine.research.api.MetricValue;
import com.financeengine.research.api.PricePoint;
import com.financeengine.research.api.RuleSet;
import com.financeengine.research.api.SavedShortlist;
import com.financeengine.research.api.ScoreMetric;
import com.financeengine.research.api.ScreenEntry;
import com.financeengine.research.api.ScreenReason;
import com.financeengine.research.api.ScreenResult;
import com.financeengine.research.api.ScreenRules;
import com.financeengine.research.api.ShortlistSummary;
import com.financeengine.research.api.Shortlists;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Remembers what it was asked, and answers with made-up results. */
class StandInResearch implements Shortlists, CompanyScores {

    static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final Instant CREATED = Instant.parse("2026-06-30T10:15:30Z");

    final List<Object> received = new ArrayList<>();
    RuntimeException failure;
    boolean missing;

    static CompanyScore score() {
        return new CompanyScore(Industry.GENERAL, Optional.of(FiguresBasis.CONSOLIDATED),
                Optional.of(LocalDate.of(2026, 3, 31)), List.of(ID),
                Optional.of(new PricePoint(LocalDate.of(2026, 6, 29), new BigDecimal("345.60"))),
                List.of(new MetricValue(ScoreMetric.ROE, Optional.of(new BigDecimal("2E+1")),
                                Optional.of(new BigDecimal("75.00"))),
                        new MetricValue(ScoreMetric.ROCE, Optional.empty(), Optional.empty())),
                Map.of(Component.GROWTH, new BigDecimal("65.00")), Optional.empty(), 1, 2,
                Set.of(CompanyWarning.LOSS), false, true, true, Optional.of(ID));
    }

    static CompanyScore unknownScore() {
        return new CompanyScore(Industry.INSURER, Optional.empty(), Optional.empty(), List.of(),
                Optional.empty(), List.of(), Map.of(), Optional.empty(), 0, 0, Set.of(), false,
                false, false, Optional.empty());
    }

    private static ScreenResult result(ScreenRules rules, LocalDate asOf) {
        return new ScreenResult(asOf, "v1", rules,
                List.of(new ScreenEntry(ID, "Alpha", List.of(), score())),
                List.of(new ScreenEntry(ID, "Beta",
                        List.of(ScreenReason.excludedWarning(CompanyWarning.LOSS)), score())),
                List.of(new ScreenEntry(ID, "Gamma",
                        List.of(ScreenReason.scoreUnknown(Component.RISK)), unknownScore())));
    }

    @Override
    public Optional<CompanyScore> score(UUID companyId, LocalDate asOf) {
        take(companyId, asOf);
        return missing ? Optional.empty() : Optional.of(score());
    }

    @Override
    public RuleSet addRuleSet(String name, ScreenRules rules) {
        take(name, rules);
        return new RuleSet(ID, name, rules, CREATED);
    }

    @Override
    public List<RuleSet> ruleSets(int limit) {
        take(limit);
        return List.of(new RuleSet(ID, "Steady",
                new ScreenRules(Set.of(), Map.of(), Set.of(), false), CREATED));
    }

    @Override
    public ScreenResult screen(ScreenRules rules, LocalDate asOf) {
        take(rules, asOf);
        return result(rules, asOf);
    }

    @Override
    public SavedShortlist save(String name, ScreenRules rules, LocalDate asOf) {
        take(name, rules, asOf);
        return new SavedShortlist(ID, name, CREATED, result(rules, asOf));
    }

    @Override
    public List<ShortlistSummary> shortlists(int limit) {
        take(limit);
        return List.of(new ShortlistSummary(ID, "June", LocalDate.of(2026, 6, 30), "v1", CREATED));
    }

    @Override
    public Optional<SavedShortlist> shortlist(UUID id) {
        take(id);
        return missing ? Optional.empty() : Optional.of(new SavedShortlist(id, "June", CREATED,
                result(new ScreenRules(Set.of(), Map.of(), Set.of(), true),
                        LocalDate.of(2026, 6, 30))));
    }

    private void take(Object... values) {
        if (failure != null) {
            throw failure;
        }
        received.addAll(List.of(values));
    }
}
