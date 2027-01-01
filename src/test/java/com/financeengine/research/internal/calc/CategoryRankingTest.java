package com.financeengine.research.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.financeengine.marketdata.api.NavPoint;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class CategoryRankingTest {

    private static final LocalDate AS_OF = LocalDate.of(2026, 6, 30);
    private static final LocalDate FIVE_AGO = LocalDate.of(2021, 6, 30);
    private static final LocalDate THREE_AGO = LocalDate.of(2023, 6, 30);
    private static final List<LocalDate> MONTHS =
            IntStream.rangeClosed(0, 60).mapToObj(FIVE_AGO::plusMonths).toList();
    private static final List<LocalDate> HAND_DATES = List.of(FIVE_AGO, LocalDate.of(2021, 12, 31),
            LocalDate.of(2022, 6, 30), THREE_AGO, LocalDate.of(2024, 6, 30),
            LocalDate.of(2025, 6, 30), AS_OF);
    // about as many as an Indian exchange closes for in a year
    private static final Set<MonthDay> HOLIDAYS = Set.of(MonthDay.of(1, 26), MonthDay.of(2, 19),
            MonthDay.of(3, 1), MonthDay.of(3, 14), MonthDay.of(3, 31), MonthDay.of(4, 10),
            MonthDay.of(4, 14), MonthDay.of(5, 1), MonthDay.of(8, 15), MonthDay.of(8, 27),
            MonthDay.of(10, 2), MonthDay.of(10, 21), MonthDay.of(10, 22), MonthDay.of(11, 5),
            MonthDay.of(12, 25));
    /** Business days, and the dates the tests work their figures out on. */
    private static final List<LocalDate> DAYS = businessDays();

    @Test
    void handWorkedCategoryOfFiveFunds() {
        CategoryRanking ranking = CategoryRanking.of(List.of(
                hand(1, "100", "105", "110", "121", "133.1", "146.41", "161.051"),
                hand(2, "100", "106", "112", "127.401984", "159.25248", "199.0656", "248.832"),
                hand(3, "100", "110", "120", "100", "90", "100", "100"),
                hand(4, "100", "125", "156.25", "195.3125", "156.25", "125", "100"),
                hand(5, "100", "90", "110", "121", "133.1", "146.41", "161.051")), AS_OF);

        assertThat(ranking.excluded()).isEmpty();
        assertThat(ranking.funds()).map(ScoredFund::rounded)
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("risk").containsExactly(
                scored(2, 1, "96.25", "20.00", "25.00", "0.00"),
                scored(1, 2, "70.00", "10.00", "10.00", "0.00"),
                scored(5, 3, "58.75", "10.00", "10.00", "10.00"),
                scored(3, 4, "20.00", "0.00", "0.00", "25.00"),
                scored(4, 5, "5.00", "0.00", "-20.00", "48.80"));
    }

    @Test
    void equalFundsShareThePercentileAndAreOrderedBySchemeCode() {
        CategoryRanking ranking = CategoryRanking.of(
                List.of(flat(14), flat(12), flat(15), flat(11), flat(13)), AS_OF);

        assertThat(ranking.funds()).extracting(ScoredFund::schemeCode)
                .containsExactly(11, 12, 13, 14, 15);
        assertThat(ranking.funds()).extracting(ScoredFund::categoryRank)
                .containsExactly(1, 2, 3, 4, 5);
        assertThat(ranking.funds()).allSatisfy(
                fund -> assertThat(fund.score()).isEqualByComparingTo("50"));
    }

    @Test
    void equalScoresAreOrderedByFiveYearReturnThenSchemeCode() {
        ScoredFund lowerReturn = scored(1, 1, "80", "9", "1", "1");
        ScoredFund higherReturn = scored(3, 1, "80", "12", "1", "1");
        ScoredFund higherReturnLaterCode = scored(4, 1, "80", "12.0", "1", "1");
        ScoredFund higherScore = scored(9, 1, "81", "1", "1", "1");

        List<ScoredFund> best = ScoredFund.best(
                List.of(lowerReturn, higherReturnLaterCode, higherScore, higherReturn), 3);

        assertThat(best).containsExactly(higherScore, higherReturn, higherReturnLaterCode);
    }

    @Test
    void aFundWithoutAFiveYearStartPriceHasShortHistory() {
        CategoryRanking ranking = withPeers(priced(9, after(FIVE_AGO)));

        assertExcluded(ranking, Exclusion.SHORT_HISTORY);
    }

    @Test
    void theFiveYearStartPriceMayBeSevenDaysEarlyButNotEight() {
        assertIncluded(withPeers(moved(FIVE_AGO, FIVE_AGO, FIVE_AGO.minusDays(7))));
        assertExcluded(withPeers(moved(FIVE_AGO, FIVE_AGO, FIVE_AGO.minusDays(8))),
                Exclusion.SHORT_HISTORY);
    }

    @Test
    void theEndPriceMayBeSevenDaysOldButNotEight() {
        assertIncluded(withPeers(moved(AS_OF.minusDays(7), AS_OF, AS_OF.minusDays(7))));
        assertExcluded(withPeers(moved(AS_OF.minusDays(8), AS_OF, AS_OF.minusDays(8))),
                Exclusion.NOT_CURRENT);
    }

    @Test
    void theThreeYearStartPriceMayBeSevenDaysEarlyButNotEight() {
        assertIncluded(withPeers(
                moved(THREE_AGO.minusDays(7), THREE_AGO, THREE_AGO.minusDays(7))));
        assertExcluded(withPeers(
                moved(THREE_AGO.minusDays(8), THREE_AGO, THREE_AGO.minusDays(8))),
                Exclusion.INCOMPLETE);
    }

    @Test
    void pricesAfterTheAsOfDateAreIgnored() {
        List<NavPoint> points = new ArrayList<>(flat(9).points());
        points.add(point(AS_OF.plusDays(1), "1000"));

        assertIncluded(withPeers(new FundSeries(9, points)));
    }

    @Test
    void completenessOfNinetyFivePercentIsEnoughAndLessIsNot() {
        // a multiple of twenty dates, so that 95% of them is a whole number
        List<LocalDate> expected = without(DAYS, spread(DAYS.size() % 20));
        List<FundSeries> peers = IntStream.rangeClosed(1, 5)
                .mapToObj(code -> priced(code, expected)).toList();
        int twentieth = expected.size() / 20;
        List<LocalDate> nineteen = without(expected, spread(twentieth, expected));
        List<LocalDate> eighteen = without(expected, spread(twentieth + 1, expected));

        CategoryRanking enough = CategoryRanking.of(plus(peers, priced(9, nineteen)), AS_OF);
        CategoryRanking tooFew = CategoryRanking.of(plus(peers, priced(9, eighteen)), AS_OF);

        assertThat(enough.funds()).filteredOn(fund -> fund.schemeCode() == 9).singleElement()
                .satisfies(fund -> assertThat(fund.completeness()).isEqualByComparingTo("95"));
        assertExcluded(tooFew, Exclusion.INCOMPLETE);
    }

    @Test
    void aDateIsExpectedWhenHalfTheFundsThatExistedFiveYearsAgoHaveIt() {
        LocalDate extra = FIVE_AGO.plusDays(10);
        // a Saturday
        List<LocalDate> withExtra = new ArrayList<>(DAYS);
        withExtra.add(extra);
        List<FundSeries> funds = new ArrayList<>();
        IntStream.rangeClosed(1, 3).forEach(code -> funds.add(priced(code, withExtra)));
        IntStream.rangeClosed(4, 6).forEach(code -> funds.add(flat(code)));
        // too young to be counted: with them, three of nine would be less than half
        IntStream.rangeClosed(7, 9)
                .forEach(code -> funds.add(priced(code, after(FIVE_AGO.plusMonths(11)))));

        CategoryRanking halfHaveIt = CategoryRanking.of(funds, AS_OF);
        CategoryRanking fewerHaveIt = CategoryRanking.of(plus(funds, flat(10)), AS_OF);

        assertThat(completenessOf(halfHaveIt, 4)).isEqualTo(BigDecimal.valueOf(DAYS.size() * 100L)
                .divide(BigDecimal.valueOf(DAYS.size() + 1L), 2, RoundingMode.HALF_UP));
        assertThat(completenessOf(halfHaveIt, 1)).isEqualTo(new BigDecimal("100.00"));
        assertThat(completenessOf(fewerHaveIt, 4)).isEqualTo(new BigDecimal("100.00"));
    }

    @Test
    void aChangeOfMoreThanTwentyFivePercentIsAPriceJump() {
        assertIncluded(withPeers(steppedTo(9, MONTHS.get(30), "125")));
        assertIncluded(withPeers(steppedTo(9, MONTHS.get(30), "75")));
        assertExcluded(withPeers(steppedTo(9, MONTHS.get(30), "125.01")), Exclusion.PRICE_JUMP);
        assertExcluded(withPeers(steppedTo(9, MONTHS.get(30), "74.99")), Exclusion.PRICE_JUMP);
    }

    @Test
    void aJumpBeforeTheFiveYearStartPriceDoesNotCount() {
        List<NavPoint> points = new ArrayList<>(flat(9).points());
        points.add(point(FIVE_AGO.minusMonths(1), "10"));

        assertIncluded(withPeers(new FundSeries(9, points)));
    }

    @Test
    void aPriceThatIsNotPositiveIsTreatedAsAJump() {
        FundSeries zeros = new FundSeries(9,
                DAYS.stream().map(date -> point(date, "0")).toList());

        assertExcluded(withPeers(zeros), Exclusion.PRICE_JUMP);
    }

    @Test
    void aCategoryWithFewerThanFiveFundsLeftIsNotRanked() {
        CategoryRanking ranking = CategoryRanking.of(List.of(flat(1), flat(2), flat(3), flat(4),
                priced(5, after(FIVE_AGO))), AS_OF);

        assertThat(ranking.funds()).isEmpty();
        assertThat(ranking.excluded()).containsExactlyInAnyOrderEntriesOf(
                Map.of(Exclusion.SHORT_HISTORY, 1, Exclusion.SMALL_CATEGORY, 4));
    }

    @Test
    void aFundIsCountedUnderOneReasonOnly() {
        FundSeries youngAndClosed = priced(9, DAYS.stream().filter(date -> date.isAfter(MONTHS.get(11))
                && date.isBefore(MONTHS.get(40))).toList());

        assertExcluded(withPeers(youngAndClosed), Exclusion.SHORT_HISTORY);
    }

    @Test
    void anEmptySeriesIsShortHistory() {
        assertExcluded(withPeers(new FundSeries(9, List.of())), Exclusion.SHORT_HISTORY);
    }

    @Test
    void aCategoryWithNoSharedDateIsIncompleteRatherThanADivisionByZero() {
        // the others have nothing within the five years, so no date is held by half of them
        List<FundSeries> funds = new ArrayList<>(IntStream.rangeClosed(1, 4)
                .mapToObj(code -> priced(code, List.of(FIVE_AGO.minusDays(code))))
                .toList());
        funds.add(flat(5));

        CategoryRanking ranking = CategoryRanking.of(funds, AS_OF);

        assertThat(ranking.funds()).isEmpty();
        assertThat(ranking.excluded()).containsExactlyInAnyOrderEntriesOf(
                Map.of(Exclusion.NOT_CURRENT, 4, Exclusion.INCOMPLETE, 1));
    }

    @Test
    void fiveFundsWithOnlyMonthlyPricesAreNotRankedThoughTheyAgreeOnEveryDate() {
        CategoryRanking ranking = allPriced(MONTHS);

        assertThat(ranking.funds()).isEmpty();
        assertThat(ranking.excluded()).containsExactly(Map.entry(Exclusion.INCOMPLETE, 5));
    }

    @Test
    void fundsPricedOnEveryBusinessDayButHolidaysAreRankedAsComplete() {
        CategoryRanking ranking = allPriced(DAYS);

        assertThat(ranking.excluded()).isEmpty();
        assertThat(ranking.funds()).hasSize(5).allSatisfy(
                fund -> assertThat(fund.completeness()).isEqualByComparingTo("100"));
    }

    @Test
    void fundsPricedOnEveryCalendarDayAreRankedBesideThosePricedOnBusinessDays() {
        FundSeries daily = priced(9, FIVE_AGO.datesUntil(AS_OF.plusDays(1)).toList());

        assertIncluded(withPeers(daily));
        assertThat(allPriced(FIVE_AGO.datesUntil(AS_OF.plusDays(1)).toList()).funds()).hasSize(5);
    }

    @Test
    void everyOneOfTheFiveYearsNeeds220Prices() {
        for (int year = 0; year < 5; year++) {
            LocalDate from = AS_OF.minusYears(year + 1L);
            LocalDate to = AS_OF.minusYears(year);
            List<LocalDate> inYear = DAYS.stream()
                    .filter(date -> date.isAfter(from) && date.isBefore(to)).toList();
            int spare = (int) DAYS.stream()
                    .filter(date -> date.isAfter(from) && !date.isAfter(to)).count() - 220;

            assertThat(allPriced(without(DAYS, spread(spare, inYear))).funds()).hasSize(5);
            assertThat(allPriced(without(DAYS, spread(spare + 1, inYear))).excluded())
                    .containsExactly(Map.entry(Exclusion.INCOMPLETE, 5));
        }
    }

    @Test
    void pricesMayBeFourteenDaysApartButNotFifteenEvenIfEveryFundHasTheSameHole() {
        LocalDate before = LocalDate.of(2024, 1, 10);

        assertThat(allPriced(holeBetween(before, before.plusDays(14))).funds()).hasSize(5);
        assertThat(allPriced(holeBetween(before, before.plusDays(15))).excluded())
                .containsExactly(Map.entry(Exclusion.INCOMPLETE, 5));
    }

    @Test
    void theExclusionCountsCannotBeChanged() {
        CategoryRanking ranked = withPeers(priced(9, after(FIVE_AGO)));
        CategoryRanking notRanked = CategoryRanking.of(List.of(flat(1)), AS_OF);

        for (CategoryRanking ranking : List.of(ranked, notRanked)) {
            assertThatExceptionOfType(UnsupportedOperationException.class)
                    .isThrownBy(() -> ranking.excluded().put(Exclusion.NOT_CURRENT, 1));
        }
    }

    @Test
    void anUnchangedPriceHasNoVolatilityNoFallAndNothingToRecover() {
        FundRisk risk = riskOf(withPeers(flat(9)), 9);

        assertThat(risk).isEqualTo(risk("0.00", "0.00", "0.00", 0));
    }

    @Test
    void aFallThatWasWonBackShowsHowLongThatTook() {
        List<NavPoint> points = DAYS.stream().map(date -> point(date,
                !date.isBefore(MONTHS.get(30)) && date.isBefore(MONTHS.get(36)) ? "80" : "100")).toList();

        FundRisk risk = riskOf(withPeers(new FundSeries(9, points)), 9);

        // 58 months unchanged, one of -20% and one of +25%; 6 one-year periods of 49 lose 20%
        assertThat(risk).isEqualTo(risk("14.44", "-20.00", "0.00", 183));
    }

    @Test
    void aFallNotYetWonBackHasNoRecoveryTime() {
        FundRisk risk = riskOf(withPeers(steppedTo(9, MONTHS.get(30), "80")), 9);

        assertThat(risk.recoveryDays()).isNull();
        assertThat(risk.lowestYearReturn()).isEqualByComparingTo("-20");
    }

    @Test
    void theTimeToRecoverIsThatOfTheLargestFall() {
        FundSeries fund = hand(9, "100", "90", "100", "80", "90", "100", "100");

        CategoryRanking ranking = CategoryRanking.of(List.of(fund, hand(1, "100", "100", "100", "100", "100",
                "100", "100"), hand(2, "100", "100", "100", "100", "100", "100", "100"), hand(3, "100", "100",
                "100", "100", "100", "100", "100"), hand(4, "100", "100", "100", "100", "100", "100", "100")),
                AS_OF);

        // from the low of 80 on 30 June 2023 to 100 again on 30 June 2025
        assertThat(riskOf(ranking, 9).recoveryDays()).isEqualTo(731);
    }

    @Test
    void theRecoveryIsMeasuredFromTheSamePricesAsTheWorstFall() {
        // the high is the price the five years start from, three days before the date five years ago
        LocalDate high = FIVE_AGO.minusDays(3);
        List<NavPoint> points = new ArrayList<>(after(FIVE_AGO).stream()
                .map(date -> point(date, date.isBefore(MONTHS.get(6)) ? "80" : "100")).toList());
        points.add(point(high, "100"));

        CategoryRanking ranking = withPeers(new FundSeries(9, points));

        assertThat(ranking.funds()).filteredOn(fund -> fund.schemeCode() == 9).singleElement()
                .satisfies(fund -> assertThat(fund.worstFall()).isEqualByComparingTo("20"));
        // from the low on 1 July 2021 to 30 December 2021
        assertThat(riskOf(ranking, 9).recoveryDays()).isEqualTo(182);
    }

    @Test
    void ofTwoEquallyLargeFallsOneNotWonBackMeansNotRecovered() {
        CategoryRanking ranking = CategoryRanking.of(List.of(
                hand(9, "100", "80", "100", "80", "90", "90", "90"),
                hand(1, "100", "100", "100", "100", "100", "100", "100"),
                hand(2, "100", "100", "100", "100", "100", "100", "100"),
                hand(3, "100", "100", "100", "100", "100", "100", "100"),
                hand(4, "100", "100", "100", "100", "100", "100", "100")), AS_OF);

        assertThat(riskOf(ranking, 9).recoveryDays()).isNull();
    }

    @Test
    void withTooFewMonthlyPricesNeitherVolatilityNorOneYearReturnsAreGiven() {
        // no price in the nine days up to seven of the monthly dates
        CategoryRanking ranking = allPriced(DAYS.stream()
                .filter(date -> IntStream.iterate(3, month -> month <= 39, month -> month + 6)
                        .mapToObj(MONTHS::get)
                        .noneMatch(end -> date.isAfter(end.minusDays(9)) && !date.isAfter(end)))
                .toList());

        assertThat(riskOf(ranking, 1)).isEqualTo(new FundRisk(null, null, null, 0));
    }

    private static FundRisk riskOf(CategoryRanking ranking, int schemeCode) {
        return ranking.funds().stream().filter(fund -> fund.schemeCode() == schemeCode)
                .findFirst().orElseThrow().rounded().risk();
    }

    private static FundRisk risk(String volatility, String lowest, String middle, Integer recoveryDays) {
        return new FundRisk(new BigDecimal(volatility), new BigDecimal(lowest), new BigDecimal(middle),
                recoveryDays);
    }

    private static CategoryRanking withPeers(FundSeries fund) {
        return CategoryRanking.of(
                List.of(flat(1), flat(2), flat(3), flat(4), flat(5), fund), AS_OF);
    }

    private static void assertIncluded(CategoryRanking ranking) {
        assertThat(ranking.excluded()).isEmpty();
        assertThat(ranking.funds()).extracting(ScoredFund::schemeCode).contains(9);
    }

    private static void assertExcluded(CategoryRanking ranking, Exclusion reason) {
        assertThat(ranking.excluded()).containsExactly(Map.entry(reason, 1));
        assertThat(ranking.funds()).hasSize(5).extracting(ScoredFund::schemeCode).doesNotContain(9);
    }

    private static BigDecimal completenessOf(CategoryRanking ranking, int schemeCode) {
        return ranking.funds().stream().filter(fund -> fund.schemeCode() == schemeCode)
                .findFirst().orElseThrow().rounded().completeness();
    }

    private static List<FundSeries> plus(List<FundSeries> funds, FundSeries one) {
        List<FundSeries> all = new ArrayList<>(funds);
        all.add(one);
        return all;
    }

    private static FundSeries flat(int code) {
        return priced(code, DAYS);
    }

    private static CategoryRanking allPriced(List<LocalDate> dates) {
        return CategoryRanking.of(
                IntStream.rangeClosed(1, 5).mapToObj(code -> priced(code, dates)).toList(), AS_OF);
    }

    private static FundSeries priced(int code, List<LocalDate> dates) {
        return new FundSeries(code, dates.stream().map(date -> point(date, "100")).toList());
    }

    /** Fund 9 with no price from {@code first} to {@code last}, but one on {@code instead}. */
    private static FundSeries moved(LocalDate first, LocalDate last, LocalDate instead) {
        TreeSet<LocalDate> dates = new TreeSet<>(DAYS);
        dates.removeIf(date -> !date.isBefore(first) && !date.isAfter(last));
        dates.add(instead);
        return priced(9, List.copyOf(dates));
    }

    private static List<LocalDate> holeBetween(LocalDate before, LocalDate after) {
        TreeSet<LocalDate> dates = new TreeSet<>(DAYS);
        dates.removeIf(date -> date.isAfter(before) && date.isBefore(after));
        dates.add(before);
        dates.add(after);
        return List.copyOf(dates);
    }

    private static List<LocalDate> after(LocalDate date) {
        return DAYS.stream().filter(day -> day.isAfter(date)).toList();
    }

    private static List<LocalDate> without(List<LocalDate> dates, Predicate<LocalDate> dropped) {
        return dates.stream().filter(dropped.negate()).toList();
    }

    private static Predicate<LocalDate> spread(int count) {
        return spread(count, DAYS);
    }

    /** That many of the dates, far apart and neither the first nor the last. */
    private static Predicate<LocalDate> spread(int count, List<LocalDate> dates) {
        Set<LocalDate> chosen = new TreeSet<>();
        IntStream.range(0, count)
                .forEach(i -> chosen.add(dates.get((int) ((i + 0.5) * dates.size() / count))));
        return chosen::contains;
    }

    private static List<LocalDate> businessDays() {
        TreeSet<LocalDate> days = new TreeSet<>(MONTHS);
        days.addAll(HAND_DATES);
        FIVE_AGO.datesUntil(AS_OF)
                .filter(date -> date.getDayOfWeek() != DayOfWeek.SATURDAY
                        && date.getDayOfWeek() != DayOfWeek.SUNDAY
                        && !HOLIDAYS.contains(MonthDay.from(date)))
                .forEach(days::add);
        return List.copyOf(days);
    }

    private static FundSeries steppedTo(int code, LocalDate from, String nav) {
        return new FundSeries(code, DAYS.stream()
                .map(date -> point(date, date.isBefore(from) ? "100" : nav)).toList());
    }

    /** Each price stands from its hand date until the next one. */
    private static FundSeries hand(int code, String... navs) {
        return new FundSeries(code, DAYS.stream()
                .map(date -> point(date, navs[(int) HAND_DATES.stream()
                        .filter(changed -> !changed.isAfter(date)).count() - 1]))
                .toList());
    }

    private static NavPoint point(LocalDate date, String nav) {
        return new NavPoint(date, new BigDecimal(nav));
    }

    private static ScoredFund scored(int code, int rank, String score, String return5y,
            String return3y, String worstFall) {
        return new ScoredFund(code, rank, 5, new BigDecimal(score).setScale(2),
                new BigDecimal(return5y).setScale(2), new BigDecimal(return3y).setScale(2),
                new BigDecimal(worstFall).setScale(2), new BigDecimal("100.00"), FundRisk.UNKNOWN);
    }
}
