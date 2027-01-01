package com.financeengine.research.internal.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The funds of one category ranked against each other (RFC 0004), best first, and how many were
 * left out for each reason.
 */
public record CategoryRanking(List<ScoredFund> funds, Map<Exclusion, Integer> excluded) {

    public CategoryRanking {
        excluded = Map.copyOf(excluded);
    }

    private static final MathContext PRECISION = MathContext.DECIMAL128;
    private static final int SMALLEST_CATEGORY = 5;
    private static final int LEAST_COMPLETENESS = 95;

    /** What one fund is compared by. */
    private record Measures(int schemeCode, BigDecimal return5y, BigDecimal return3y,
            BigDecimal worstFall, BigDecimal completeness, FundRisk risk) {
    }

    /** {@code funds} are all the funds of the category, one series each. */
    public static CategoryRanking of(List<FundSeries> funds, LocalDate asOf) {
        List<PriceHistory> histories = funds.stream()
                .map(series -> new PriceHistory(series, asOf)).toList();
        Set<LocalDate> expected = expectedDates(histories);
        Map<Exclusion, Integer> excluded = new EnumMap<>(Exclusion.class);
        List<Measures> measured = new ArrayList<>();
        for (PriceHistory history : histories) {
            Exclusion reason = exclusion(history, expected, asOf);
            if (reason == null) {
                measured.add(measure(history, expected, asOf));
            } else {
                excluded.merge(reason, 1, Integer::sum);
            }
        }
        if (measured.size() < SMALLEST_CATEGORY) {
            if (!measured.isEmpty()) {
                excluded.put(Exclusion.SMALL_CATEGORY, measured.size());
            }
            return new CategoryRanking(List.of(), excluded);
        }
        return new CategoryRanking(ranked(measured), excluded);
    }

    /** Those on which at least half of the funds that existed five years ago have a price. */
    private static Set<LocalDate> expectedDates(List<PriceHistory> histories) {
        List<PriceHistory> existed = histories.stream()
                .filter(history -> history.priceYearsAgo(5).isPresent()).toList();
        Map<LocalDate, Integer> fundsWithPrice = new HashMap<>();
        existed.forEach(history -> history.datesWithin(5)
                .forEach(date -> fundsWithPrice.merge(date, 1, Integer::sum)));
        return fundsWithPrice.entrySet().stream()
                .filter(entry -> entry.getValue() * 2 >= existed.size())
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    /** Null when the fund can be ranked. */
    private static Exclusion exclusion(PriceHistory history, Set<LocalDate> expected,
            LocalDate asOf) {
        var start = history.priceYearsAgo(5);
        if (start.isEmpty()) {
            return Exclusion.SHORT_HISTORY;
        }
        var end = history.priceAt(asOf);
        if (end.isEmpty()) {
            return Exclusion.NOT_CURRENT;
        }
        // peers that all miss the same dates hide them, so each fund is also held to its own floor;
        // a gap where the three years begin leaves no 3-year return, however complete the rest
        // and with no expected date there is nothing to be complete against
        if (!history.pricedRegularly(5) || history.priceYearsAgo(3).isEmpty() || expected.isEmpty()
                || present(history, expected) * 100L < (long) expected.size() * LEAST_COMPLETENESS) {
            return Exclusion.INCOMPLETE;
        }
        return history.jumpsBetween(start.get().getKey(), end.get().getKey())
                ? Exclusion.PRICE_JUMP : null;
    }

    private static long present(PriceHistory history, Set<LocalDate> expected) {
        return history.datesWithin(5).stream().filter(expected::contains).count();
    }

    private static Measures measure(PriceHistory history, Set<LocalDate> expected, LocalDate asOf) {
        var start = history.priceYearsAgo(5).orElseThrow();
        var middle = history.priceYearsAgo(3).orElseThrow();
        var end = history.priceAt(asOf).orElseThrow();
        BigDecimal completeness = BigDecimal.valueOf(present(history, expected) * 100)
                .divide(BigDecimal.valueOf(expected.size()), PRECISION);
        return new Measures(history.schemeCode(),
                YearlyReturn.percent(start.getValue(), end.getValue(), 5),
                YearlyReturn.percent(middle.getValue(), end.getValue(), 3),
                history.worstFall(start.getKey(), end.getKey()),
                completeness,
                FundRisk.of(history, asOf));
    }

    private static List<ScoredFund> ranked(List<Measures> peers) {
        List<ScoredFund> best = ScoredFund.best(
                peers.stream().map(fund -> scored(fund, peers)).toList(), peers.size());
        List<ScoredFund> ranked = new ArrayList<>();
        for (ScoredFund fund : best) {
            ranked.add(new ScoredFund(fund.schemeCode(), ranked.size() + 1, fund.categorySize(),
                    fund.score(), fund.return5y(), fund.return3y(), fund.worstFall(),
                    fund.completeness(), fund.risk()));
        }
        return List.copyOf(ranked);
    }

    /**
     * {@code 0.4 P5 + 0.3 P3 + 0.3 Pfall} with {@code P = 100 x halves / (2 (n - 1))}, reduced to
     * one division so that equal standings give exactly equal scores.
     */
    private static ScoredFund scored(Measures fund, List<Measures> peers) {
        int weighted = 4 * halvesBeaten(fund, peers, Measures::return5y, Comparator.naturalOrder())
                + 3 * halvesBeaten(fund, peers, Measures::return3y, Comparator.naturalOrder())
                + 3 * halvesBeaten(fund, peers, Measures::worstFall, Comparator.reverseOrder());
        BigDecimal score = BigDecimal.valueOf(5L * weighted)
                .divide(BigDecimal.valueOf(peers.size() - 1L), PRECISION);
        return new ScoredFund(fund.schemeCode(), 0, peers.size(), score, fund.return5y(),
                fund.return3y(), fund.worstFall(), fund.completeness(), fund.risk());
    }

    /** Two for each peer that is worse and one for each that is equal. */
    private static int halvesBeaten(Measures fund, List<Measures> peers,
            Function<Measures, BigDecimal> value, Comparator<BigDecimal> worstFirst) {
        int halves = 0;
        for (Measures peer : peers) {
            if (peer != fund) {
                int standing = worstFirst.compare(value.apply(fund), value.apply(peer));
                halves += standing > 0 ? 2 : standing == 0 ? 1 : 0;
            }
        }
        return halves;
    }
}
