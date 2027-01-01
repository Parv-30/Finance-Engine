package com.financeengine.research.internal.ranking;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.LeftOut;
import com.financeengine.marketdata.api.LeftOutReason;
import com.financeengine.marketdata.api.ListedFund;
import com.financeengine.marketdata.api.LoadedRange;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.research.api.Exclusion;
import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.FundRankings;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import com.financeengine.research.api.UnknownCategoryException;
import com.financeengine.research.internal.calc.CategoryRanking;
import com.financeengine.research.internal.calc.FundSeries;
import com.financeengine.research.internal.calc.ScoredFund;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

class RankingService implements FundRankings {

    private static final int YEARS = 5;
    // How old a price may be and still stand for a date.
    private static final int DAYS_A_PRICE_STANDS = 7;

    private final FundCatalogue catalogue;
    private final Map<FundGroup, GroupResult> kept = new ConcurrentHashMap<>();

    RankingService(FundCatalogue catalogue) {
        this.catalogue = catalogue;
    }

    /** What was worked out for a group; {@code etfs} are in no category. */
    private record GroupResult(LoadedRange range, long revision, Map<String, CategoryRanking> categories,
            Map<Integer, ListedFund> funds, Map<Integer, String> categoryOf,
            Map<String, Map<Exclusion, Integer>> leftOut, int etfs, int unclassified,
            Map<String, LocalDate> newestPrice) {
    }

    @Override
    public Ranking top(FundGroup group, Optional<String> category, int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be from 1 to " + MAX_LIMIT);
        }
        List<String> names = FundCategories.names(group);
        if (category.isPresent() && !names.contains(category.get())) {
            throw new UnknownCategoryException(group);
        }
        Optional<LoadedRange> range = catalogue.loadedRange();
        if (range.isEmpty() || !reachesBackFarEnough(range.get())) {
            return new Ranking(RankingState.HISTORY_NOT_LOADED, range.map(LoadedRange::through).orElse(null),
                    names, Map.of(), 0, List.of());
        }
        // One calculation at a time for a group; a second request waits for its result.
        // The revision is read before the prices, so that a change made meanwhile is seen next time.
        GroupResult result = kept.compute(group, (key, previous) -> {
            long revision = catalogue.priceRevision();
            return previous != null && previous.range().equals(range.get()) && previous.revision() == revision
                    ? previous
                    : calculate(key, range.get(), revision);
        });
        List<String> wanted = category.map(List::of).orElse(names);
        // The days covered can run past the last published price, so that price's own date is shown.
        LocalDate newest = wanted.stream()
                .map(result.newestPrice()::get)
                .filter(date -> date != null)
                .max(LocalDate::compareTo)
                .orElse(range.get().through());
        return new Ranking(RankingState.READY, newest, names,
                excluded(result, wanted, category.isEmpty()), result.unclassified(), best(result, wanted, limit));
    }

    private static boolean reachesBackFarEnough(LoadedRange range) {
        return !range.from().isAfter(earliestPriceNeeded(range.through()));
    }

    private static LocalDate earliestPriceNeeded(LocalDate asOf) {
        return asOf.minusYears(YEARS).minusDays(DAYS_A_PRICE_STANDS);
    }

    private GroupResult calculate(FundGroup group, LoadedRange range, long revision) {
        LocalDate asOf = range.through();
        Map<String, List<ListedFund>> listed = new HashMap<>();
        List<Integer> unlisted = new ArrayList<>();
        for (ListedFund fund : catalogue.directGrowthFunds()) {
            Optional<FundCategories.Category> found = category(fund.category());
            if (found.isEmpty()) {
                unlisted.add(fund.schemeCode());
            } else if (found.get().group() == group) {
                listed.computeIfAbsent(found.get().name(), name -> new ArrayList<>()).add(fund);
            }
        }
        Map<String, CategoryRanking> rankings = new HashMap<>();
        Map<Integer, ListedFund> funds = new HashMap<>();
        Map<Integer, String> categoryOf = new HashMap<>();
        Map<String, LocalDate> newestPrice = new HashMap<>();
        listed.forEach((name, peers) -> {
            peers.forEach(fund -> {
                funds.put(fund.schemeCode(), fund);
                categoryOf.put(fund.schemeCode(), name);
            });
            rankings.put(name, rank(peers, asOf, date -> newestPrice.merge(name, date,
                    (one, other) -> one.isAfter(other) ? one : other)));
        });
        Map<String, Map<Exclusion, Integer>> leftOut = new HashMap<>();
        int etfs = 0;
        for (LeftOut count : catalogue.leftOut(asOf.minusDays(DAYS_A_PRICE_STANDS))) {
            if (count.reason() == LeftOutReason.ETF) {
                etfs += group == FundGroup.INDEX_AND_OTHER ? count.count() : 0;
            } else {
                category(count.category()).filter(found -> found.group() == group)
                        .ifPresent(found -> leftOut
                                .computeIfAbsent(found.name(), name -> new EnumMap<>(Exclusion.class))
                                .merge(Exclusion.valueOf(count.reason().name()), count.count(), Integer::sum));
            }
        }
        // only those with a current price: an old heading of a fund long closed is nothing to report
        int unclassified = catalogue.series(unlisted, asOf.minusDays(DAYS_A_PRICE_STANDS), asOf).size();
        return new GroupResult(range, revision, rankings, funds, categoryOf, leftOut, etfs, unclassified, newestPrice);
    }

    private static Optional<FundCategories.Category> category(String heading) {
        return heading == null ? Optional.empty() : FundCategories.of(heading);
    }

    /** One category at a time, so that only its prices are in memory. */
    private CategoryRanking rank(List<ListedFund> peers, LocalDate asOf, Consumer<LocalDate> priceDate) {
        Map<Integer, List<NavPoint>> prices = catalogue.series(
                peers.stream().map(ListedFund::schemeCode).toList(), earliestPriceNeeded(asOf), asOf);
        prices.values().forEach(series -> priceDate.accept(series.getLast().date()));
        CategoryRanking ranking = CategoryRanking.of(prices.entrySet().stream()
                .map(entry -> new FundSeries(entry.getKey(), entry.getValue()))
                .toList(), asOf);
        // With no price in all these years a fund is closed; the calculation would call it young.
        int closed = peers.size() - prices.size();
        if (closed == 0) {
            return ranking;
        }
        var excluded = new HashMap<>(ranking.excluded());
        excluded.merge(com.financeengine.research.internal.calc.Exclusion.NOT_CURRENT, closed, Integer::sum);
        return new CategoryRanking(ranking.funds(), excluded);
    }

    private static Map<Exclusion, Integer> excluded(GroupResult result, List<String> categories, boolean wholeGroup) {
        Map<Exclusion, Integer> excluded = new EnumMap<>(Exclusion.class);
        if (wholeGroup && result.etfs() > 0) {
            excluded.put(Exclusion.ETF, result.etfs());
        }
        for (String category : categories) {
            result.leftOut().getOrDefault(category, Map.of())
                    .forEach((reason, count) -> excluded.merge(reason, count, Integer::sum));
            CategoryRanking ranking = result.categories().get(category);
            if (ranking != null) {
                ranking.excluded().forEach(
                        (reason, count) -> excluded.merge(Exclusion.valueOf(reason.name()), count, Integer::sum));
            }
        }
        return Collections.unmodifiableMap(excluded);
    }

    private static List<RankedFund> best(GroupResult result, List<String> categories, int limit) {
        List<ScoredFund> ranked = categories.stream()
                .map(result.categories()::get)
                .filter(ranking -> ranking != null)
                .flatMap(ranking -> ranking.funds().stream())
                .toList();
        List<RankedFund> best = new ArrayList<>();
        for (ScoredFund unrounded : ScoredFund.best(ranked, limit)) {
            ScoredFund fund = unrounded.rounded();
            best.add(new RankedFund(best.size() + 1, fund.schemeCode(), result.funds().get(fund.schemeCode()).name(),
                    result.categoryOf().get(fund.schemeCode()), fund.categoryRank(), fund.categorySize(),
                    fund.score(), fund.return5y(), fund.return3y(), fund.worstFall(), fund.completeness(),
                    fund.risk().volatility(), fund.risk().lowestYearReturn(), fund.risk().middleYearReturn(),
                    fund.risk().recoveryDays()));
        }
        return List.copyOf(best);
    }
}
