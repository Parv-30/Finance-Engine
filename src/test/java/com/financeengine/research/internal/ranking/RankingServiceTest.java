package com.financeengine.research.internal.ranking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.financeengine.marketdata.api.FundCatalogue;
import com.financeengine.marketdata.api.LeftOut;
import com.financeengine.marketdata.api.LeftOutReason;
import com.financeengine.marketdata.api.ListedFund;
import com.financeengine.marketdata.api.LoadedRange;
import com.financeengine.marketdata.api.NavPoint;
import com.financeengine.research.api.Exclusion;
import com.financeengine.research.api.FundGroup;
import com.financeengine.research.api.RankedFund;
import com.financeengine.research.api.Ranking;
import com.financeengine.research.api.RankingState;
import com.financeengine.research.api.UnknownCategoryException;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RankingServiceTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 6, 30);
    private static final LocalDate FIVE_AGO = LocalDate.of(2021, 6, 30);
    private static final String LARGE = heading("Equity Scheme - Large Cap Fund");
    private static final String LARGE_NEW = heading("Equity Schemes - Large Cap Fund");
    private static final String MID = heading("Equity Scheme - Mid Cap Fund");
    private static final String LIQUID = heading("Debt Scheme - Liquid Fund");
    private static final String ETF = heading("Exchange Traded Funds (ETFs) - Equity");

    private final FakeCatalogue catalogue = new FakeCatalogue();
    private final RankingService service = new RankingService(catalogue);

    @Test
    void noRankingWithoutHistory() {
        catalogue.range = null;

        Ranking ranking = service.top(FundGroup.EQUITY, Optional.empty(), 20);

        assertNotLoaded(ranking);
        assertThat(ranking.asOf()).isNull();
    }

    @Test
    void noRankingUntilTheRangeStartsAWeekBeforeTheFiveYearDate() {
        catalogue.funds(LARGE, 1, 5);
        catalogue.range = new LoadedRange(FIVE_AGO.minusDays(6), AS_OF);

        Ranking tooShort = service.top(FundGroup.EQUITY, Optional.empty(), 20);

        assertNotLoaded(tooShort);
        assertThat(tooShort.asOf()).isEqualTo(AS_OF);
        catalogue.range = new LoadedRange(FIVE_AGO.minusDays(7), AS_OF);
        assertThat(service.top(FundGroup.EQUITY, Optional.empty(), 20).state()).isEqualTo(RankingState.READY);
    }

    @Test
    void theBestOfAllCategoriesOfTheGroupWithOldAndNewHeadingsTogether() {
        catalogue.funds(LARGE, 1, 3);
        catalogue.funds(LARGE_NEW, 4, 5);
        catalogue.funds(MID, 11, 15);
        catalogue.funds(LIQUID, 21, 25);

        Ranking ranking = service.top(FundGroup.EQUITY, Optional.empty(), 3);

        assertThat(ranking.asOf()).isEqualTo(AS_OF);
        assertThat(ranking.categories()).isEqualTo(FundCategories.names(FundGroup.EQUITY));
        assertThat(ranking.excluded()).isEmpty();
        // the higher the code, the higher the return, and the best of each category scores 100
        assertThat(ranking.funds()).extracting(RankedFund::position, RankedFund::schemeCode,
                        RankedFund::category, RankedFund::categoryRank, RankedFund::categorySize)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(1, 15, "Mid Cap", 1, 5),
                        org.assertj.core.groups.Tuple.tuple(2, 5, "Large Cap", 1, 5),
                        org.assertj.core.groups.Tuple.tuple(3, 14, "Mid Cap", 2, 5));
        RankedFund first = ranking.funds().getFirst();
        assertThat(first.name()).isEqualTo("Fund 15");
        assertThat(first.score()).isEqualTo(new BigDecimal("85.00"));
        assertThat(first.completeness()).isEqualTo(new BigDecimal("100.00"));
        assertThat(first.worstFall()).isEqualTo(new BigDecimal("0.00"));
        assertThat(first.return5y().scale()).isEqualTo(2);
        assertThat(first.return3y().scale()).isEqualTo(2);
    }

    @Test
    void theDateShownIsThatOfTheNewestPriceUsedNotOfTheDaysCovered() {
        catalogue.funds(LARGE, 1, 5);
        // covered for three more days, in which no price was published
        catalogue.range = new LoadedRange(FIVE_AGO.minusDays(14), AS_OF.plusDays(3));

        Ranking ranking = service.top(FundGroup.EQUITY, Optional.empty(), 20);

        assertThat(ranking.state()).isEqualTo(RankingState.READY);
        assertThat(ranking.asOf()).isEqualTo(AS_OF);
    }

    @Test
    void aCategoryNarrowsTheListAndTheCounts() {
        catalogue.funds(LARGE, 1, 5);
        catalogue.funds(MID, 11, 15);
        catalogue.young(LARGE, 6);
        catalogue.young(MID, 16);
        catalogue.young(MID, 17);
        catalogue.leftOut.add(new LeftOut(MID, LeftOutReason.UNCLAIMED, 2));

        Ranking mid = service.top(FundGroup.EQUITY, Optional.of("Mid Cap"), 100);
        Ranking all = service.top(FundGroup.EQUITY, Optional.empty(), 100);

        assertThat(mid.funds()).extracting(RankedFund::schemeCode).containsExactly(15, 14, 13, 12, 11);
        assertThat(mid.funds()).extracting(RankedFund::position).containsExactly(1, 2, 3, 4, 5);
        assertThat(mid.categories()).isEqualTo(all.categories());
        assertThat(mid.excluded()).containsExactlyInAnyOrderEntriesOf(
                Map.of(Exclusion.SHORT_HISTORY, 2, Exclusion.UNCLAIMED, 2));
        assertThat(all.funds()).hasSize(10);
        assertThat(all.excluded()).containsExactlyInAnyOrderEntriesOf(
                Map.of(Exclusion.SHORT_HISTORY, 3, Exclusion.UNCLAIMED, 2));
    }

    @Test
    void leftOutFundsCountInTheGroupOfTheirHeadingAndEtfsUnderIndexAndOther() {
        catalogue.leftOut.add(new LeftOut(ETF, LeftOutReason.ETF, 7));
        catalogue.leftOut.add(new LeftOut(LIQUID, LeftOutReason.NO_PLAN_OR_OPTION, 4));
        catalogue.leftOut.add(new LeftOut(heading("Income"), LeftOutReason.NO_PLAN_OR_OPTION, 9));

        assertThat(service.top(FundGroup.INDEX_AND_OTHER, Optional.empty(), 20).excluded())
                .containsExactly(Map.entry(Exclusion.ETF, 7));
        assertThat(service.top(FundGroup.INDEX_AND_OTHER, Optional.of("Index Funds"), 20).excluded()).isEmpty();
        assertThat(service.top(FundGroup.DEBT, Optional.empty(), 20).excluded())
                .containsExactly(Map.entry(Exclusion.NO_PLAN_OR_OPTION, 4));
        assertThat(service.top(FundGroup.EQUITY, Optional.empty(), 20).excluded()).isEmpty();
        assertThat(catalogue.pricedSince).isEqualTo(AS_OF.minusDays(7));
    }

    @Test
    void currentFundsWithAnUnlistedHeadingAreCountedAsUnclassifiedAndNotRanked() {
        catalogue.funds(heading("Income"), 1, 5);
        catalogue.closed(heading("Growth"), 6);

        Ranking ranking = service.top(FundGroup.EQUITY, Optional.empty(), 20);

        assertThat(ranking.unclassified()).isEqualTo(5);
        assertThat(ranking.funds()).isEmpty();
    }

    @Test
    void aFundWithNoPriceInTheFiveYearsIsClosedNotYoung() {
        catalogue.funds(LARGE, 1, 5);
        catalogue.closed(LARGE, 6);

        assertThat(service.top(FundGroup.EQUITY, Optional.empty(), 20).excluded())
                .containsExactly(Map.entry(Exclusion.NOT_CURRENT, 1));
    }

    @Test
    void theLimitIsOneToAHundred() {
        catalogue.funds(LARGE, 1, 5);

        assertThat(service.top(FundGroup.EQUITY, Optional.empty(), 1).funds()).hasSize(1);
        assertThat(service.top(FundGroup.EQUITY, Optional.empty(), 100).funds()).hasSize(5);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.top(FundGroup.EQUITY, Optional.empty(), 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.top(FundGroup.EQUITY, Optional.empty(), 101));
    }

    @Test
    void aCategoryThatIsNotOneOfTheGroupIsRefused() {
        assertThatExceptionOfType(UnknownCategoryException.class)
                .isThrownBy(() -> service.top(FundGroup.EQUITY, Optional.of("Liquid"), 20));
        assertThatExceptionOfType(UnknownCategoryException.class)
                .isThrownBy(() -> service.top(FundGroup.EQUITY, Optional.of("large cap"), 20));
    }

    @Test
    void oneResultForAGroupIsKeptUntilTheLoadedRangeChanges() {
        catalogue.funds(LARGE, 1, 5);

        service.top(FundGroup.EQUITY, Optional.empty(), 20);
        service.top(FundGroup.EQUITY, Optional.of("Large Cap"), 2);
        assertThat(catalogue.listings).isEqualTo(1);

        catalogue.range = new LoadedRange(catalogue.range.from(), AS_OF.plusDays(1));
        // no price is dated on the new day
        assertThat(service.top(FundGroup.EQUITY, Optional.empty(), 20).asOf()).isEqualTo(AS_OF);
        assertThat(catalogue.listings).isEqualTo(2);
    }

    @Test
    void aResultIsWorkedOutAgainWhenThePricesChangeWithinTheSameRange() {
        catalogue.funds(LARGE, 1, 5);
        service.top(FundGroup.EQUITY, Optional.empty(), 20);

        catalogue.revision++;
        service.top(FundGroup.EQUITY, Optional.empty(), 20);
        service.top(FundGroup.EQUITY, Optional.empty(), 20);

        assertThat(catalogue.listings).isEqualTo(2);
    }

    @Test
    void pricesAreAskedForFromAWeekBeforeTheFiveYearDate() {
        catalogue.funds(LARGE, 1, 5);

        service.top(FundGroup.EQUITY, Optional.empty(), 20);

        assertThat(catalogue.asked).contains(FIVE_AGO.minusDays(7) + ".." + AS_OF);
    }

    private static void assertNotLoaded(Ranking ranking) {
        assertThat(ranking.state()).isEqualTo(RankingState.HISTORY_NOT_LOADED);
        assertThat(ranking.funds()).isEmpty();
        assertThat(ranking.excluded()).isEmpty();
        assertThat(ranking.unclassified()).isZero();
    }

    private static String heading(String inside) {
        return "Open Ended Schemes(" + inside + ")";
    }

    private static final class FakeCatalogue implements FundCatalogue {

        private final Map<Integer, ListedFund> funds = new LinkedHashMap<>();
        private final Map<Integer, List<NavPoint>> prices = new LinkedHashMap<>();
        private final List<LeftOut> leftOut = new ArrayList<>();
        private final List<String> asked = new ArrayList<>();
        private LoadedRange range = new LoadedRange(FIVE_AGO.minusDays(14), AS_OF);
        private LocalDate pricedSince;
        private int listings;
        private long revision;

        /** Five years of business-day prices, rising faster the higher the code. */
        void funds(String heading, int first, int last) {
            IntStream.rangeClosed(first, last).forEach(code -> add(heading, code, FIVE_AGO));
        }

        void young(String heading, int code) {
            add(heading, code, FIVE_AGO.plusMonths(12));
        }

        void closed(String heading, int code) {
            funds.put(code, new ListedFund(code, "Fund " + code, heading));
        }

        private void add(String heading, int code, LocalDate first) {
            closed(heading, code);
            prices.put(code, first.datesUntil(AS_OF.plusDays(1))
                    .filter(day -> day.getDayOfWeek().getValue() <= DayOfWeek.FRIDAY.getValue())
                    .map(day -> new NavPoint(day, BigDecimal.valueOf(
                            100_000L + ChronoUnit.DAYS.between(FIVE_AGO, day) * code * 3, 2)))
                    .toList());
        }

        @Override
        public List<ListedFund> directGrowthFunds() {
            listings++;
            return List.copyOf(funds.values());
        }

        @Override
        public List<LeftOut> leftOut(LocalDate since) {
            pricedSince = since;
            return leftOut;
        }

        @Override
        public Optional<LoadedRange> loadedRange() {
            return Optional.ofNullable(range);
        }

        @Override
        public long priceRevision() {
            return revision;
        }

        @Override
        public Map<Integer, List<NavPoint>> series(List<Integer> codes, LocalDate from, LocalDate to) {
            asked.add(from + ".." + to);
            Map<Integer, List<NavPoint>> found = new LinkedHashMap<>();
            for (Integer code : codes) {
                List<NavPoint> within = prices.getOrDefault(code, List.of()).stream()
                        .filter(point -> !point.date().isBefore(from) && !point.date().isAfter(to))
                        .toList();
                if (!within.isEmpty()) {
                    found.put(code, within);
                }
            }
            return found;
        }
    }
}
