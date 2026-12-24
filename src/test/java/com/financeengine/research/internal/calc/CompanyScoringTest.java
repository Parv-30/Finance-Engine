package com.financeengine.research.internal.calc;

import static com.financeengine.research.internal.calc.FigureItem.*;
import static com.financeengine.research.internal.calc.Metric.*;
import static com.financeengine.research.internal.calc.ScoreComponent.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** Made-up figures; money is written in crore of rupees, as in RFC 0005. */
class CompanyScoringTest {

    private static final LocalDate Y = LocalDate.of(2026, 3, 31);
    private static final LocalDate Y1 = LocalDate.of(2025, 3, 31);
    private static final LocalDate Y3 = LocalDate.of(2023, 3, 31);
    private static final LocalDate AS_OF = LocalDate.of(2026, 6, 30);
    private static final Scorecard CARD = Scorecard.current();
    private static final StaleLimits LIMITS = new StaleLimits(18, 10);

    /** A company under construction: one of the two RFC examples, then changed by a test. */
    private static final class Case {
        CompanyKind kind;
        final Map<LocalDate, Map<FigureItem, BigDecimal>> years = new java.util.TreeMap<>();
        String close;
        LocalDate priceDate = AS_OF;
        String factor = "1";
        LocalDate publishedOn;
        final Map<LocalDate, BigDecimal> actions = new java.util.TreeMap<>();
        boolean held;
        boolean missingAction;
        LocalDate asOf = AS_OF;

        Case set(LocalDate year, FigureItem item, String value) {
            var figures = years.computeIfAbsent(year, key -> new EnumMap<>(FigureItem.class));
            boolean unscaled = item == EPS_BASIC || item == SHARES_OUTSTANDING
                    || item == NET_NPA_PERCENT || item == CAPITAL_ADEQUACY_PERCENT;
            BigDecimal number = new BigDecimal(value);
            figures.put(item, unscaled ? number : number.movePointRight(7));
            return this;
        }

        Case without(LocalDate year, FigureItem item) {
            years.get(year).remove(item);
            return this;
        }

        List<AnnualFigures> figures() {
            List<AnnualFigures> list = new ArrayList<>();
            years.forEach((end, values) -> list.add(new AnnualFigures(end,
                    Optional.ofNullable(publishedOn), values)));
            return list;
        }

        Optional<MarketPrice> price() {
            return Optional.ofNullable(close).map(value -> new MarketPrice(priceDate,
                    new BigDecimal(value),
                    from -> Optional.ofNullable(factor)
                            .map(value0 -> new BigDecimal(value0).multiply(actionsSince(from)))));
        }

        /** As {@link MarketPrice} asks: an action after the price date is taken back out. */
        private BigDecimal actionsSince(LocalDate from) {
            BigDecimal product = BigDecimal.ONE;
            for (var action : actions.entrySet()) {
                LocalDate exDate = action.getKey();
                if (exDate.isAfter(from) && !exDate.isAfter(priceDate)) {
                    product = product.multiply(action.getValue());
                } else if (exDate.isAfter(priceDate) && !exDate.isAfter(from)) {
                    product = product.divide(action.getValue());
                }
            }
            return product;
        }

        /** One new share for each held. */
        Case bonus(String exDate) {
            actions.put(LocalDate.parse(exDate), new BigDecimal("0.5"));
            return this;
        }

        ScoreResult score() {
            return CompanyScoring.score(CARD, LIMITS, new ScoringInput(kind, List.of(), figures(),
                    price(), held, missingAction, asOf));
        }
    }

    private static Case general() {
        Case c = new Case();
        c.kind = CompanyKind.GENERAL;
        c.close = "345.60";
        c.set(Y3, REVENUE, "1000").set(Y3, PROFIT_AFTER_TAX, "100");
        c.set(Y1, EQUITY, "828").set(Y1, BORROWINGS_LONG, "150").set(Y1, BORROWINGS_SHORT, "57")
                .set(Y1, REVENUE, "1200");
        c.set(Y, REVENUE, "1331").set(Y, FINANCE_COSTS, "27").set(Y, PROFIT_BEFORE_TAX, "243")
                .set(Y, PROFIT_AFTER_TAX, "172.8").set(Y, PROFIT_OWNERS, "172.8")
                .set(Y, EQUITY, "900").set(Y, BORROWINGS_LONG, "200")
                .set(Y, BORROWINGS_SHORT, "25")
                .set(Y, SHARES_OUTSTANDING, "100000000").set(Y, EPS_BASIC, "17.28")
                .set(Y, OPERATING_CASH_FLOW, "150");
        return c;
    }

    private static Case bank() {
        Case c = new Case();
        c.kind = CompanyKind.BANK;
        c.close = "200";
        c.set(Y3, PROFIT_AFTER_TAX, "100").set(Y3, ADVANCES, "1000");
        c.set(Y1, TOTAL_ASSETS, "11000").set(Y1, EQUITY, "1100");
        c.set(Y, TOTAL_ASSETS, "12040").set(Y, EQUITY, "1204").set(Y, PROFIT_AFTER_TAX, "172.8")
                .set(Y, PROFIT_OWNERS, "172.8").set(Y, ADVANCES, "1331")
                .set(Y, NET_NPA_PERCENT, "1").set(Y, CAPITAL_ADEQUACY_PERCENT, "16")
                .set(Y, EPS_BASIC, "10").set(Y, SHARES_OUTSTANDING, "120400000");
        return c;
    }

    private static BigDecimal two(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }

    private static void assertMetric(ScoreResult result, Metric metric, String value,
            String score) {
        MetricScore found = result.metric(metric).orElseThrow();
        assertThat(found.value().map(CompanyScoringTest::two))
                .isEqualTo(Optional.ofNullable(value).map(BigDecimal::new).map(CompanyScoringTest::two));
        assertThat(found.score().map(CompanyScoringTest::two))
                .isEqualTo(Optional.ofNullable(score).map(BigDecimal::new).map(CompanyScoringTest::two));
    }

    private static void assertUnknown(ScoreResult result, Metric metric) {
        assertMetric(result, metric, null, null);
    }

    private static void assertKnownBad(ScoreResult result, Metric metric) {
        assertMetric(result, metric, null, "0");
    }

    @Test
    void handWorkedGeneralExample() {
        ScoreResult result = general().score();

        assertMetric(result, ROE, "20", "75");
        assertMetric(result, ROCE, "25", "75");
        assertMetric(result, REVENUE_CAGR, "10", "50");
        assertMetric(result, PROFIT_CAGR, "20", "80");
        assertMetric(result, DEBT_TO_EQUITY, "0.25", "87.5");
        assertMetric(result, INTEREST_COVER, "10", "100");
        assertMetric(result, PRICE_TO_EARNINGS, "20", "62.5");
        assertMetric(result, PRICE_TO_BOOK, "3.84", "45");
        ScoreResult shown = result.rounded();
        assertThat(shown.components()).containsExactly(
                Map.entry(QUALITY, new BigDecimal("75.00")),
                Map.entry(GROWTH, new BigDecimal("65.00")),
                Map.entry(RISK, new BigDecimal("93.75")),
                Map.entry(VALUATION, new BigDecimal("53.75")));
        assertThat(shown.overall()).contains(new BigDecimal("72.38"));
        assertThat(result.knownMetrics()).isEqualTo(8);
        assertThat(result.totalMetrics()).isEqualTo(8);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.periodEnd()).contains(Y);
        assertThat(result.basis()).contains(ReportingBasis.STANDALONE);
        assertThat(result.scorecardVersion()).isEqualTo("2");
    }

    @ParameterizedTest
    @EnumSource(names = {"BANK", "NBFC"})
    void handWorkedLenderExample(CompanyKind kind) {
        Case c = bank();
        c.kind = kind;

        ScoreResult result = c.score();

        assertMetric(result, ROA, "1.5", "50");
        assertMetric(result, ROE, "15", "70");
        assertMetric(result, ADVANCES_CAGR, "10", "50");
        assertMetric(result, PROFIT_CAGR, "20", "80");
        assertMetric(result, NET_NPA, "1", "80");
        assertMetric(result, CAPITAL_ADEQUACY, "16", "50");
        assertMetric(result, PRICE_TO_EARNINGS, "20", "62.5");
        assertMetric(result, PRICE_TO_BOOK, "2", "75");
        assertThat(result.rounded().components()).containsExactly(
                Map.entry(QUALITY, new BigDecimal("60.00")),
                Map.entry(GROWTH, new BigDecimal("65.00")),
                Map.entry(RISK, new BigDecimal("65.00")),
                Map.entry(VALUATION, new BigDecimal("68.75")));
        assertThat(result.rounded().overall()).contains(new BigDecimal("64.44"));
    }

    @ParameterizedTest
    @CsvSource({"8, 0", "24, 100", "7, 0", "30, 100", "12, 25"})
    void scoreRunsLinearlyFromZeroToFullAndStopsThere(String roe, String score) {
        BigDecimal profit = new BigDecimal(roe).multiply(new BigDecimal("8.64"));

        ScoreResult result = general().set(Y, PROFIT_OWNERS, profit.toPlainString()).score();

        assertMetric(result, ROE, roe, score);
    }

    @Test
    void consolidatedIsUsedWheneverThereIsOneAndNeverMixedWithStandalone() {
        Case c = general();
        var consolidated = List.of(new AnnualFigures(Y1, Optional.empty(), Map.of(REVENUE, BigDecimal.TEN)));

        ScoreResult result = CompanyScoring.score(CARD, LIMITS, new ScoringInput(c.kind,
                consolidated, c.figures(), c.price(), false, false, AS_OF));

        assertThat(result.basis()).contains(ReportingBasis.CONSOLIDATED);
        assertThat(result.periodEnd()).contains(Y1);
        assertThat(result.knownMetrics()).isZero();
    }

    @Test
    void latestYearIsUsedWhateverTheOrder() {
        Case c = general();
        List<AnnualFigures> newestFirst = c.figures().reversed();

        ScoreResult result = CompanyScoring.score(CARD, LIMITS, new ScoringInput(c.kind,
                List.of(), newestFirst, c.price(), false, false, AS_OF));

        assertThat(result.rounded().overall()).contains(new BigDecimal("72.38"));
    }

    @Test
    void noStatementsLeaveEverythingUnknown() {
        Case c = general();
        c.years.clear();

        ScoreResult result = c.score();

        assertThat(result.basis()).isEmpty();
        assertThat(result.periodEnd()).isEmpty();
        assertThat(result.components()).isEmpty();
        assertThat(result.overall()).isEmpty();
        assertThat(result.knownMetrics()).isZero();
        assertThat(result.totalMetrics()).isEqualTo(8);
        assertThat(result.staleFigures()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        "EQUITY, ROE DEBT_TO_EQUITY PRICE_TO_BOOK ROCE",
        "PROFIT_BEFORE_TAX, ROCE INTEREST_COVER", "FINANCE_COSTS, ROCE INTEREST_COVER",
        "BORROWINGS_LONG, ROCE DEBT_TO_EQUITY",
        "BORROWINGS_SHORT, ROCE DEBT_TO_EQUITY", "REVENUE, REVENUE_CAGR",
        "PROFIT_AFTER_TAX, PROFIT_CAGR", "EPS_BASIC, PRICE_TO_EARNINGS",
        "SHARES_OUTSTANDING, PRICE_TO_BOOK"})
    void aMissingFigureMakesItsMetricsUnknown(FigureItem item, String metrics) {
        ScoreResult result = general().without(Y, item).score();

        String[] unknown = metrics.split(" ");
        for (String metric : unknown) {
            assertUnknown(result, Metric.valueOf(metric));
        }
        assertThat(result.knownMetrics()).isEqualTo(8 - unknown.length);
        assertThat(result.overall()).isEmpty();
    }

    @Test
    void oneUnknownMetricMakesItsComponentUnknownButNotTheOthers() {
        ScoreResult result = general().without(Y, EPS_BASIC).score();

        assertThat(result.components()).containsOnlyKeys(QUALITY, GROWTH, RISK);
        assertThat(result.overall()).isEmpty();
    }

    @Test
    void minorityInterestIsPartOfCapitalEmployedAndZeroWhenAbsent() {
        Case zero = general().set(Y, MINORITY_INTEREST, "0").set(Y1, MINORITY_INTEREST, "0");
        assertThat(zero.score().rounded().overall()).contains(new BigDecimal("72.38"));

        Case some = general().set(Y, MINORITY_INTEREST, "270");
        assertMetric(some.score(), ROCE, "22.22", "61.11");
    }

    @Test
    void standaloneReturnOnEquityUsesProfitAfterTaxWhenThereIsNoOwnersProfit() {
        assertMetric(general().without(Y, PROFIT_OWNERS).score(), ROE, "20", "75");
        assertMetric(bank().without(Y, PROFIT_OWNERS).score(), ROE, "15", "70");
        assertUnknown(general().without(Y, PROFIT_OWNERS).without(Y, PROFIT_AFTER_TAX).score(),
                ROE);
    }

    @Test
    void ownersProfitComesBeforeProfitAfterTax() {
        assertMetric(general().set(Y, PROFIT_OWNERS, "86.4").score(), ROE, "10", "12.5");
    }

    @ParameterizedTest
    @EnumSource(names = {"GENERAL", "BANK"})
    void consolidatedReturnOnEquityNeedsTheOwnersProfit(CompanyKind kind) {
        Case c = kind == CompanyKind.GENERAL ? general() : bank();
        c.without(Y, PROFIT_OWNERS);

        ScoreResult result = CompanyScoring.score(CARD, LIMITS, new ScoringInput(c.kind,
                c.figures(), List.of(), c.price(), false, false, AS_OF));

        assertUnknown(result, ROE);
    }

    @ParameterizedTest
    @CsvSource({"BANK, TOTAL_ASSETS, ROA", "BANK, ADVANCES, ADVANCES_CAGR",
        "NBFC, TOTAL_ASSETS, ROA", "NBFC, ADVANCES, ADVANCES_CAGR"})
    void aMissingLenderFigureMakesItsMetricUnknown(CompanyKind kind, FigureItem item,
            Metric metric) {
        Case c = bank().without(Y, item);
        c.kind = kind;

        ScoreResult result = c.score();

        assertUnknown(result, metric);
        assertThat(result.knownMetrics()).isEqualTo(7);
        assertThat(result.overall()).isEmpty();
    }

    @Test
    void averagesNeedTheYearBeforeAndGrowthNeedsThreeYearsBefore() {
        Case noYearBefore = general();
        noYearBefore.years.remove(Y1);
        assertUnknown(noYearBefore.score(), ROE);
        assertUnknown(noYearBefore.score(), ROCE);

        Case noThirdYear = general();
        noThirdYear.years.remove(Y3);
        assertUnknown(noThirdYear.score(), REVENUE_CAGR);
        assertUnknown(noThirdYear.score(), PROFIT_CAGR);
    }

    @ParameterizedTest
    @CsvSource({"0", "-5"})
    void growthFromNothingOrLessIsUnknown(String earlier) {
        ScoreResult result = general().set(Y3, REVENUE, earlier)
                .set(Y3, PROFIT_AFTER_TAX, earlier).score();

        assertUnknown(result, REVENUE_CAGR);
        assertUnknown(result, PROFIT_CAGR);
    }

    @Test
    void growthDownToALossScoresZero() {
        assertKnownBad(general().set(Y, PROFIT_AFTER_TAX, "-10").score(), PROFIT_CAGR);
        assertMetric(general().set(Y, PROFIT_AFTER_TAX, "0").score(), PROFIT_CAGR, "-100", "0");
    }

    @ParameterizedTest
    @CsvSource({"-2", "0"})
    void aLossScoresZeroForPriceToEarnings(String eps) {
        assertKnownBad(general().set(Y, EPS_BASIC, eps).score(), PRICE_TO_EARNINGS);
    }

    @ParameterizedTest
    @CsvSource({"0", "-100"})
    void equityOfNothingOrLessScoresZero(String equity) {
        ScoreResult result = general().set(Y, EQUITY, equity).score();

        assertKnownBad(result, ROE);
        assertKnownBad(result, PRICE_TO_BOOK);
        assertKnownBad(result, DEBT_TO_EQUITY);
        assertThat(result.warnings()).contains(Warning.EQUITY_NOT_POSITIVE)
                .doesNotContain(Warning.HIGH_DEBT);
    }

    @ParameterizedTest
    @CsvSource({"0", "-100", "-900"})
    void equityOfNothingOrLessTheYearBeforeScoresZeroForReturnOnEquity(String equity) {
        assertKnownBad(general().set(Y1, EQUITY, equity).score(), ROE);
    }

    @ParameterizedTest
    @CsvSource({
        "-900, 828", "900, -1000", "-900, -900",
        // exactly nothing employed in one year
        "-225, 828", "900, -207"})
    void capitalEmployedOfNothingOrLessInEitherYearScoresZero(String equity, String before) {
        assertKnownBad(general().set(Y, EQUITY, equity).set(Y1, EQUITY, before).score(), ROCE);
    }

    @Test
    void averageAssetsOfNothingAreUnknown() {
        assertUnknown(bank().set(Y, TOTAL_ASSETS, "0").set(Y1, TOTAL_ASSETS, "0").score(), ROA);
    }

    @Test
    void sharesOfNothingAreUnknown() {
        assertUnknown(general().set(Y, SHARES_OUTSTANDING, "0").score(), PRICE_TO_BOOK);
    }

    @Test
    void noFinanceCostsGiveFullInterestCoverAndNegativeOnesAreUnknown() {
        assertMetric(general().set(Y, FINANCE_COSTS, "0").score(), INTEREST_COVER, null, "100");
        assertUnknown(general().set(Y, FINANCE_COSTS, "-1").score(), INTEREST_COVER);
    }

    @Test
    void noPriceOrAPriceThatIsNotPositiveLeavesValuationUnknown() {
        for (String close : new String[] {null, "0"}) {
            Case c = general();
            c.close = close;

            ScoreResult result = c.score();

            assertUnknown(result, PRICE_TO_EARNINGS);
            assertUnknown(result, PRICE_TO_BOOK);
        }
    }

    @Test
    void aPriceAfterTheAsOfDateIsNotUsed() {
        Case c = general();
        c.priceDate = AS_OF.plusDays(1);

        assertUnknown(c.score(), PRICE_TO_EARNINGS);
    }

    @Test
    void aSeriesBreakBetweenTheFigureAndThePriceLeavesValuationUnknown() {
        Case c = general();
        c.factor = null;

        ScoreResult result = c.score();

        assertUnknown(result, PRICE_TO_EARNINGS);
        assertUnknown(result, PRICE_TO_BOOK);
    }

    @Test
    void earningsAreAdjustedFromPublicationAndShareCountsFromThePeriodEnd() {
        Case c = general();
        c.close = "172.80";
        c.publishedOn = LocalDate.of(2026, 5, 20);
        List<LocalDate> asked = new ArrayList<>();
        var price = new MarketPrice(AS_OF, new BigDecimal(c.close), from -> {
            asked.add(from);
            return Optional.of(new BigDecimal(from.equals(Y) ? "0.5" : "1"));
        });

        ScoreResult result = CompanyScoring.score(CARD, LIMITS, new ScoringInput(c.kind,
                List.of(), c.figures(), Optional.of(price), false, false, AS_OF));

        assertThat(asked).contains(Y, c.publishedOn);
        assertMetric(result, PRICE_TO_EARNINGS, "10", "93.75");
        assertMetric(result, PRICE_TO_BOOK, "3.84", "45");
    }

    @Test
    void aBonusBeforePublicationIsAlreadyInTheReportedEarnings() {
        Case c = general().set(Y, EPS_BASIC, "8.64").bonus("2026-04-15");
        c.publishedOn = LocalDate.of(2026, 5, 20);
        c.close = "172.80";

        ScoreResult result = c.score();

        assertMetric(result, PRICE_TO_EARNINGS, "20", "62.5");
        // the share count is still the one at the period end
        assertMetric(result, PRICE_TO_BOOK, "3.84", "45");
    }

    @Test
    void aBonusAfterPublicationAdjustsBoth() {
        Case c = general().bonus("2026-06-01");
        c.publishedOn = LocalDate.of(2026, 5, 20);
        c.close = "172.80";

        ScoreResult result = c.score();

        assertMetric(result, PRICE_TO_EARNINGS, "20", "62.5");
        assertMetric(result, PRICE_TO_BOOK, "3.84", "45");
    }

    @Test
    void aBonusBetweenThePriceAndALaterPublicationIsTakenOutOfTheEarnings() {
        Case c = general().set(Y, EPS_BASIC, "8.64").bonus("2026-07-02");
        c.publishedOn = LocalDate.of(2026, 7, 5);
        c.asOf = LocalDate.of(2026, 7, 6);

        assertMetric(c.score(), PRICE_TO_EARNINGS, "20", "62.5");
    }

    @ParameterizedTest
    @CsvSource({"2026-04-01", "2026-09-30"})
    void withoutAPublicationDateABonusInTheSixMonthsAfterThePeriodEndHidesEarnings(
            String exDate) {
        Case c = general().bonus(exDate);
        c.asOf = LocalDate.of(2026, 12, 1);
        c.priceDate = c.asOf;
        c.close = "172.80";

        ScoreResult result = c.score();

        assertUnknown(result, PRICE_TO_EARNINGS);
        assertMetric(result, PRICE_TO_BOOK, "3.84", "45");
    }

    @Test
    void withoutAPublicationDateABonusLaterThanSixMonthsAdjustsEarnings() {
        Case c = general().bonus("2026-10-01");
        c.asOf = LocalDate.of(2026, 12, 1);
        c.priceDate = c.asOf;
        c.close = "172.80";

        assertMetric(c.score(), PRICE_TO_EARNINGS, "20", "62.5");
    }

    @Test
    void aSeriesBreakBeforePublicationStillHidesEarnings() {
        Case c = general();
        c.publishedOn = LocalDate.of(2026, 5, 20);
        var price = new MarketPrice(AS_OF, new BigDecimal(c.close),
                from -> from.isBefore(c.publishedOn) ? Optional.empty()
                        : Optional.of(BigDecimal.ONE));

        ScoreResult result = CompanyScoring.score(CARD, LIMITS, new ScoringInput(c.kind,
                List.of(), c.figures(), Optional.of(price), false, false, AS_OF));

        assertUnknown(result, PRICE_TO_EARNINGS);
    }

    @ParameterizedTest
    @EnumSource(names = {"BANK", "NBFC"})
    void aLenderWithoutCapitalAdequacyIsJudgedOnBadLoansAloneAndSaysSo(CompanyKind kind) {
        Case c = bank().without(Y, CAPITAL_ADEQUACY_PERCENT);
        c.kind = kind;

        ScoreResult result = c.score();

        assertUnknown(result, CAPITAL_ADEQUACY);
        assertThat(result.knownMetrics()).isEqualTo(7);
        assertThat(result.rounded().components()).containsEntry(RISK, new BigDecimal("80.00"));
        // 18 + 13 + 20 + 17.1875
        assertThat(result.rounded().overall()).contains(new BigDecimal("68.19"));
        assertThat(result.capitalNotIncluded()).isTrue();
        assertThat(result.rounded().capitalNotIncluded()).isTrue();
    }

    @Test
    void theCapitalNoteIsOnlyForALenderScoredWithoutIt() {
        assertThat(bank().score().capitalNotIncluded()).isFalse();
        assertThat(general().score().capitalNotIncluded()).isFalse();
        assertThat(bank().without(Y, CAPITAL_ADEQUACY_PERCENT).without(Y, NET_NPA_PERCENT)
                .score().capitalNotIncluded()).isFalse();
    }

    @Test
    void capitalAdequacyAloneGivesNoRiskScore() {
        ScoreResult result = bank().without(Y, NET_NPA_PERCENT).score();

        assertThat(result.components()).doesNotContainKey(RISK);
        assertThat(result.capitalNotIncluded()).isFalse();
    }

    @Test
    void anNbfcWithoutItsRatiosHasNoRiskScore() {
        Case c = bank().without(Y, NET_NPA_PERCENT).without(Y, CAPITAL_ADEQUACY_PERCENT);
        c.kind = CompanyKind.NBFC;

        ScoreResult result = c.score();

        assertThat(result.components()).containsOnlyKeys(QUALITY, GROWTH, VALUATION);
        assertThat(result.overall()).isEmpty();
    }

    /** A group statement without the bad-loan ratio, and the company's own at another end. */
    private static ScoreResult companyAlone(Case group, LocalDate ownEnd) {
        var own = new AnnualFigures(ownEnd, Optional.empty(), Map.of(
                NET_NPA_PERCENT, new BigDecimal("4"),
                CAPITAL_ADEQUACY_PERCENT, new BigDecimal("18"),
                ADVANCES, BigDecimal.ONE));
        return CompanyScoring.score(CARD, LIMITS, new ScoringInput(group.kind, group.figures(),
                List.of(own), group.price(), false, false, AS_OF));
    }

    @Test
    void aBankTakesOnlyTheBadLoanRatioFromTheStandaloneStatement() {
        Case c = bank().without(Y, NET_NPA_PERCENT).without(Y, CAPITAL_ADEQUACY_PERCENT);

        ScoreResult result = companyAlone(c, Y);

        assertMetric(result, NET_NPA, "4", "20");
        assertUnknown(result, CAPITAL_ADEQUACY);
        assertThat(result.basis()).contains(ReportingBasis.CONSOLIDATED);
        assertThat(result.warnings()).contains(Warning.HIGH_NPA);
        assertThat(result.badLoansCompanyAlone()).isTrue();
        assertThat(result.rounded().badLoansCompanyAlone()).isTrue();
    }

    @Test
    void theGroupsOwnBadLoanRatioIsNeverReplaced() {
        ScoreResult result = companyAlone(bank(), Y);

        assertMetric(result, NET_NPA, "1", "80");
        assertThat(result.badLoansCompanyAlone()).isFalse();
    }

    @Test
    void aStandaloneRatioOfAnotherPeriodEndIsNotUsed() {
        for (LocalDate end : List.of(Y1, Y.minusDays(1))) {
            ScoreResult result = companyAlone(bank().without(Y, NET_NPA_PERCENT), end);

            assertUnknown(result, NET_NPA);
            assertThat(result.badLoansCompanyAlone()).isFalse();
        }
    }

    @ParameterizedTest
    @EnumSource(names = {"NBFC", "GENERAL"})
    void onlyABankTakesTheRatioFromTheStandaloneStatement(CompanyKind kind) {
        Case c = kind == CompanyKind.GENERAL ? general() : bank().without(Y, NET_NPA_PERCENT);
        c.kind = kind;

        ScoreResult result = companyAlone(c, Y);

        assertThat(result.warnings()).doesNotContain(Warning.HIGH_NPA);
        assertThat(result.badLoansCompanyAlone()).isFalse();
    }

    @Test
    void aCompanyJudgedOnStandaloneStatementsCarriesNoBadLoanNote() {
        assertThat(bank().score().badLoansCompanyAlone()).isFalse();
    }

    @Test
    void anInsurerIsNotScored() {
        Case c = general();
        c.kind = CompanyKind.INSURER;

        ScoreResult result = c.score();

        assertThat(result.metrics()).isEmpty();
        assertThat(result.components()).isEmpty();
        assertThat(result.overall()).isEmpty();
        assertThat(result.totalMetrics()).isZero();
    }

    @Test
    void figuresAreStaleWhenThePeriodEndedMoreThanEighteenMonthsBefore() {
        Case c = general();
        c.close = null;
        c.asOf = Y.plusMonths(18);
        assertThat(c.score().staleFigures()).isFalse();
        assertThat(c.score().warnings()).doesNotContain(Warning.STALE);

        c.asOf = c.asOf.plusDays(1);
        assertThat(c.score().staleFigures()).isTrue();
        assertThat(c.score().warnings()).contains(Warning.STALE);
    }

    @Test
    void aPriceIsStaleWhenMoreThanTenDaysOld() {
        Case c = general();
        c.priceDate = AS_OF.minusDays(10);
        assertThat(c.score().stalePrice()).isFalse();

        c.priceDate = AS_OF.minusDays(11);
        assertThat(c.score().stalePrice()).isTrue();
        assertThat(c.score().warnings()).containsExactly(Warning.STALE);
    }

    @Test
    void warnsOfALossAndOfFallingRevenue() {
        assertThat(general().set(Y, PROFIT_AFTER_TAX, "-1").score().warnings())
                .containsExactly(Warning.LOSS);
        assertThat(general().set(Y1, REVENUE, "1332").score().warnings())
                .containsExactly(Warning.REVENUE_DOWN);
        assertThat(general().set(Y1, REVENUE, "1331").score().warnings()).isEmpty();
    }

    @Test
    void warnsOfHighDebtAndThinInterestCoverOnlyBeyondTheLimits() {
        assertThat(general().set(Y, BORROWINGS_LONG, "1775").score().warnings()).isEmpty();
        assertThat(general().set(Y, BORROWINGS_LONG, "1776").score().warnings())
                .containsExactly(Warning.HIGH_DEBT);
        assertThat(general().set(Y, PROFIT_BEFORE_TAX, "13.5").score().warnings()).isEmpty();
        assertThat(general().set(Y, PROFIT_BEFORE_TAX, "13").score().warnings())
                .containsExactly(Warning.LOW_INTEREST_COVER);
    }

    @Test
    void doesNotJudgeALendersBorrowingsOrInterestCover() {
        Case c = bank().set(Y, BORROWINGS_LONG, "9000").set(Y, BORROWINGS_SHORT, "0")
                .set(Y, FINANCE_COSTS, "100").set(Y, PROFIT_BEFORE_TAX, "1");

        assertThat(c.score().warnings()).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(names = {"BANK", "NBFC"})
    void doesNotWarnALenderOfProfitWithoutCash(CompanyKind kind) {
        Case c = bank().set(Y, OPERATING_CASH_FLOW, "-1");
        c.kind = kind;

        assertThat(c.score().warnings()).isEmpty();
    }

    @Test
    void warnsOfProfitWithoutCashAndOfHighNpa() {
        assertThat(general().set(Y, OPERATING_CASH_FLOW, "-1").score().warnings())
                .containsExactly(Warning.PROFIT_WITHOUT_CASH);
        assertThat(bank().set(Y, NET_NPA_PERCENT, "3").score().warnings()).isEmpty();
        assertThat(bank().set(Y, NET_NPA_PERCENT, "3.01").score().warnings())
                .containsExactly(Warning.HIGH_NPA);
    }

    @Test
    void passesOnAHeldStatementAndAPossibleMissingAction() {
        Case c = general();
        c.held = true;
        c.missingAction = true;

        assertThat(c.score().warnings())
                .containsExactly(Warning.STATEMENT_HELD, Warning.POSSIBLE_MISSING_ACTION);
    }
}
