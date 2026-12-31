package com.financeengine.research.internal.calc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.financeengine.marketdata.api.NavPoint;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
        CategoryRanking ranking = withPeers(monthly(9, MONTHS.subList(1, 61)));

        assertExcluded(ranking, Exclusion.SHORT_HISTORY);
    }

    @Test
    void theFiveYearStartPriceMayBeSevenDaysEarlyButNotEight() {
        assertIncluded(withPeers(moved(FIVE_AGO, FIVE_AGO.minusDays(7))));
        assertExcluded(withPeers(moved(FIVE_AGO, FIVE_AGO.minusDays(8))), Exclusion.SHORT_HISTORY);
    }

    @Test
    void theEndPriceMayBeSevenDaysOldButNotEight() {
        assertIncluded(withPeers(moved(AS_OF, AS_OF.minusDays(7))));
        assertExcluded(withPeers(moved(AS_OF, AS_OF.minusDays(8))), Exclusion.NOT_CURRENT);
    }

    @Test
    void theThreeYearStartPriceMayBeSevenDaysEarlyButNotEight() {
        // May's price goes too, so the only earlier one is the price being moved
        List<LocalDate> dates = new ArrayList<>(MONTHS);
        dates.remove(THREE_AGO.minusMonths(1));
        dates.set(dates.indexOf(THREE_AGO), THREE_AGO.minusDays(7));
        assertIncluded(withPeers(monthly(9, dates)));

        dates.set(dates.indexOf(THREE_AGO.minusDays(7)), THREE_AGO.minusDays(8));
        assertExcluded(withPeers(monthly(9, dates)), Exclusion.INCOMPLETE);
    }

    @Test
    void pricesAfterTheAsOfDateAreIgnored() {
        List<NavPoint> points = new ArrayList<>(flat(9).points());
        points.add(point(AS_OF.plusDays(1), "1000"));

        assertIncluded(withPeers(new FundSeries(9, points)));
    }

    @Test
    void completenessOfNinetyFivePercentIsEnoughAndLessIsNot() {
        List<LocalDate> twenty = new ArrayList<>(
                IntStream.rangeClosed(0, 20).mapToObj(i -> FIVE_AGO.plusMonths(3L * i)).toList());
        twenty.remove(1);
        List<FundSeries> peers = IntStream.rangeClosed(1, 5)
                .mapToObj(code -> monthly(code, twenty)).toList();
        List<LocalDate> nineteen = new ArrayList<>(twenty);
        nineteen.remove(2);
        List<LocalDate> eighteen = new ArrayList<>(nineteen);
        eighteen.remove(2);

        CategoryRanking enough = CategoryRanking.of(plus(peers, monthly(9, nineteen)), AS_OF);
        CategoryRanking tooFew = CategoryRanking.of(plus(peers, monthly(9, eighteen)), AS_OF);

        assertThat(enough.funds()).filteredOn(fund -> fund.schemeCode() == 9).singleElement()
                .satisfies(fund -> assertThat(fund.completeness()).isEqualByComparingTo("95"));
        assertExcluded(tooFew, Exclusion.INCOMPLETE);
    }

    @Test
    void aDateIsExpectedWhenHalfTheFundsThatExistedFiveYearsAgoHaveIt() {
        LocalDate extra = FIVE_AGO.plusDays(10);
        List<LocalDate> withExtra = new ArrayList<>(MONTHS);
        withExtra.add(extra);
        List<FundSeries> funds = new ArrayList<>();
        IntStream.rangeClosed(1, 3).forEach(code -> funds.add(monthly(code, withExtra)));
        IntStream.rangeClosed(4, 6).forEach(code -> funds.add(flat(code)));
        // too young to be counted: with them, three of nine would be less than half
        IntStream.rangeClosed(7, 9)
                .forEach(code -> funds.add(monthly(code, MONTHS.subList(12, 61))));

        CategoryRanking halfHaveIt = CategoryRanking.of(funds, AS_OF);
        CategoryRanking fewerHaveIt = CategoryRanking.of(plus(funds, flat(10)), AS_OF);

        assertThat(completenessOf(halfHaveIt, 4)).isEqualTo(new BigDecimal("98.39"));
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
                MONTHS.stream().map(date -> point(date, "0")).toList());

        assertExcluded(withPeers(zeros), Exclusion.PRICE_JUMP);
    }

    @Test
    void aCategoryWithFewerThanFiveFundsLeftIsNotRanked() {
        CategoryRanking ranking = CategoryRanking.of(List.of(flat(1), flat(2), flat(3), flat(4),
                monthly(5, MONTHS.subList(1, 61))), AS_OF);

        assertThat(ranking.funds()).isEmpty();
        assertThat(ranking.excluded()).containsExactlyInAnyOrderEntriesOf(
                Map.of(Exclusion.SHORT_HISTORY, 1, Exclusion.SMALL_CATEGORY, 4));
    }

    @Test
    void aFundIsCountedUnderOneReasonOnly() {
        FundSeries youngAndClosed = monthly(9, MONTHS.subList(12, 40));

        assertExcluded(withPeers(youngAndClosed), Exclusion.SHORT_HISTORY);
    }

    @Test
    void anEmptySeriesIsShortHistory() {
        assertExcluded(withPeers(new FundSeries(9, List.of())), Exclusion.SHORT_HISTORY);
    }

    @Test
    void fundsThatShareNoDateAreIncompleteRatherThanADivisionByZero() {
        // every fund has its prices on its own days, so no date is held by half of them
        List<FundSeries> funds = IntStream.rangeClosed(1, 5)
                .mapToObj(code -> monthly(code, List.of(FIVE_AGO.minusDays(code),
                        THREE_AGO.minusDays(code), AS_OF.minusDays(code))))
                .toList();

        CategoryRanking ranking = CategoryRanking.of(funds, AS_OF);

        assertThat(ranking.funds()).isEmpty();
        assertThat(ranking.excluded()).containsExactly(Map.entry(Exclusion.INCOMPLETE, 5));
    }

    @Test
    void theExclusionCountsCannotBeChanged() {
        CategoryRanking ranked = withPeers(monthly(9, MONTHS.subList(1, 61)));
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
        List<NavPoint> points = MONTHS.stream().map(date -> point(date,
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
        List<NavPoint> points = new ArrayList<>(MONTHS.subList(1, 61).stream()
                .map(date -> point(date, date.isBefore(MONTHS.get(6)) ? "80" : "100")).toList());
        points.add(point(high, "100"));

        CategoryRanking ranking = withPeers(new FundSeries(9, points));

        assertThat(ranking.funds()).filteredOn(fund -> fund.schemeCode() == 9).singleElement()
                .satisfies(fund -> assertThat(fund.worstFall()).isEqualByComparingTo("20"));
        // from the low on 30 July 2021 to 30 December 2021
        assertThat(riskOf(ranking, 9).recoveryDays()).isEqualTo(153);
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
        CategoryRanking ranking = CategoryRanking.of(IntStream.rangeClosed(1, 5)
                .mapToObj(code -> hand(code, "100", "100", "100", "100", "100", "100", "100")).toList(), AS_OF);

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
        return monthly(code, MONTHS);
    }

    private static FundSeries monthly(int code, List<LocalDate> dates) {
        return new FundSeries(code, dates.stream().map(date -> point(date, "100")).toList());
    }

    private static FundSeries moved(LocalDate from, LocalDate to) {
        return monthly(9, MONTHS.stream().map(date -> date.equals(from) ? to : date).toList());
    }

    private static FundSeries steppedTo(int code, LocalDate from, String nav) {
        return new FundSeries(code, MONTHS.stream()
                .map(date -> point(date, date.isBefore(from) ? "100" : nav)).toList());
    }

    private static FundSeries hand(int code, String... navs) {
        return new FundSeries(code, IntStream.range(0, navs.length)
                .mapToObj(i -> point(HAND_DATES.get(i), navs[i])).toList());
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
