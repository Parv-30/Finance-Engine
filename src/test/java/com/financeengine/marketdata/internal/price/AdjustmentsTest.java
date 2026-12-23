package com.financeengine.marketdata.internal.price;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.marketdata.api.ActionKind;
import com.financeengine.marketdata.api.CorporateAction;
import com.financeengine.marketdata.api.Price;
import com.financeengine.marketdata.api.PricePoint;
import com.financeengine.marketdata.api.PriceSeries;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AdjustmentsTest {

    private static final LocalDate TODAY = day(30);
    private static final BigDecimal FORTY = new BigDecimal("40");

    @Test
    void splitMultipliesEarlierPricesByTheNewFaceValueOverTheOld() {
        var series = series(List.of(price(1, "500"), price(2, "101")), split(2, "10", "2"));

        assertAdjusted(series, "100", "101");
        assertThat(series.points().getFirst().close()).isEqualByComparingTo("500");
    }

    @Test
    void bonusMultipliesEarlierPricesByHeldOverHeldPlusNew() {
        assertAdjusted(series(List.of(price(1, "300"), price(2, "200")), bonus(2, "1", "2")), "200", "200");
    }

    @Test
    void splitAndBonusTogetherGiveTheExactWorkedValue() {
        var series = series(List.of(price(1, "900"), price(3, "450"), price(6, "300")),
                split(3, "10", "5"), bonus(5, "1", "2"));

        assertAdjusted(series, "300", "300", "300");
        assertThat(series.breakDates()).isEmpty();
        assertThat(series.suspectDates()).isEmpty();
    }

    @Test
    void theExDateItselfIsNotAdjusted() {
        assertAdjusted(series(List.of(price(2, "100")), split(2, "10", "2")), "100");
    }

    @Test
    void anOwnersFactorIsUsedForRightsMergersAndDemergers() {
        var series = series(List.of(price(1, "200"), price(5, "150")),
                factored(2, ActionKind.RIGHTS, "0.9"), factored(3, ActionKind.MERGER, "1.5"),
                factored(4, ActionKind.DEMERGER, "0.5"));

        assertAdjusted(series, "135", "150");
    }

    @Test
    void withoutAFactorNothingBeforeTheDateIsShownAsAdjusted() {
        var series = series(List.of(price(1, "200"), price(3, "180"), price(5, "90")),
                factored(3, ActionKind.DEMERGER, null), split(5, "10", "5"));

        assertThat(series.points().get(0).adjustedClose()).isNull();
        assertThat(series.points().get(1).adjustedClose()).isEqualByComparingTo("90");
        assertThat(series.points().get(2).adjustedClose()).isEqualByComparingTo("90");
        assertThat(series.breakDates()).containsExactly(day(3));
    }

    @Test
    void aDividendChangesNothing() {
        var dividend = action(2, ActionKind.DIVIDEND, null, null, null);

        assertAdjusted(series(List.of(price(1, "100"), price(2, "95")), dividend),
                "100", "95");
    }

    @Test
    void cancelledAndFutureActionsAreNotApplied() {
        var cancelled = new CorporateAction(9, "INE000A01010", day(2), ActionKind.SPLIT, number("10"), number("2"),
                null, null, "https://example.test/a", Instant.EPOCH, Instant.EPOCH);
        var series = series(List.of(price(1, "100")), cancelled, split(31, "10", "2"));

        assertAdjusted(series, "100");
    }

    @Test
    void theSameActionUnderTwoIsinsIsAppliedOnce() {
        assertAdjusted(series(List.of(price(1, "500")), split(2, "10", "2"), split(2, "10.00", "2.00")), "100");
    }

    @Test
    void twoDifferentActionsOfOneKindOnOneDateBreakTheSeries() {
        var series = series(List.of(price(1, "500")), split(2, "10", "2"), split(2, "10", "5"));

        assertThat(series.points().getFirst().adjustedClose()).isNull();
        assertThat(series.breakDates()).containsExactly(day(2));
    }

    @Test
    void aMoveOfMoreThanTheLimitWithoutAnActionIsSuspect() {
        var series = series(List.of(price(1, "100"), price(2, "140"), price(3, "83.99"), price(4, "117.60")));

        assertThat(series.suspectDates()).containsExactly(day(3), day(4));
    }

    @Test
    void anActionBetweenTheTwoDaysExplainsTheMove() {
        var series = series(List.of(price(1, "500"), price(4, "100")), split(3, "10", "2"));

        assertThat(series.suspectDates()).isEmpty();
    }

    @Test
    void theWindowKeepsTheJumpFromThePriceBeforeIt() {
        var series = Adjustments.series(List.of(price(1, "100"), price(2, "200"), price(9, "200")), List.of(),
                day(2), day(8), TODAY, FORTY);

        assertThat(series.points()).extracting(PricePoint::date).containsExactly(day(2));
        assertThat(series.suspectDates()).containsExactly(day(2));
    }

    @Test
    void anActionAfterTheWindowStillAdjustsIt() {
        var series = Adjustments.series(List.of(price(1, "500")), List.of(split(20, "10", "2")),
                day(1), day(5), TODAY, FORTY);

        assertAdjusted(series, "100");
    }

    @Test
    void oneDateWithTwoDifferentClosesIsLeftOutAndSuspect() {
        var series = series(List.of(price(1, "100"), price(2, "101"), price(2, "55"), price(3, "102"),
                price(3, "102.00")));

        assertThat(series.points()).extracting(PricePoint::date).containsExactly(day(1), day(3));
        assertThat(series.suspectDates()).containsExactly(day(2));
    }

    @Test
    void latestIsTheLastUnambiguousPriceOnOrBeforeTheDate() {
        var closes = List.of(price(3, "102"), price(1, "100"), price(5, "105"), price(4, "1"), price(4, "2"));

        assertThat(Adjustments.latest(closes, day(4))).get().extracting(Price::date).isEqualTo(day(3));
        assertThat(Adjustments.latest(closes, day(5))).get().extracting(Price::date).isEqualTo(day(5));
        assertThat(Adjustments.latest(closes, LocalDate.of(2026, 10, 31))).isEmpty();
    }

    @Test
    void perShareFactorCoversActionsAfterFromUpToAndIncludingTo() {
        var actions = List.of(split(3, "10", "5"), bonus(5, "1", "1"));

        assertThat(Adjustments.perShareFactor(actions, day(1), day(5)).orElseThrow()).isEqualByComparingTo("0.25");
        assertThat(Adjustments.perShareFactor(actions, day(3), day(5)).orElseThrow()).isEqualByComparingTo("0.5");
        assertThat(Adjustments.perShareFactor(actions, day(1), day(2)).orElseThrow()).isEqualByComparingTo("1");
    }

    @Test
    void perShareFactorIsTurnedOverWhenThePriceIsOlderThanTheFigure() {
        var actions = List.of(split(3, "10", "5"));

        assertThat(Adjustments.perShareFactor(actions, day(5), day(1)).orElseThrow()).isEqualByComparingTo("2");
    }

    @Test
    void perShareFactorIsEmptyOnlyWhenABreakLiesBetween() {
        var actions = List.of(factored(3, ActionKind.RIGHTS, null));

        assertThat(Adjustments.perShareFactor(actions, day(1), day(3))).isEmpty();
        assertThat(Adjustments.perShareFactor(actions, day(5), day(1))).isEmpty();
        assertThat(Adjustments.perShareFactor(actions, day(3), day(5))).isPresent();
    }

    private static PriceSeries series(List<Price> closes, CorporateAction... actions) {
        return Adjustments.series(closes, Arrays.asList(actions), day(1), TODAY, TODAY, FORTY);
    }

    private static void assertAdjusted(PriceSeries series, String... expected) {
        assertThat(series.points()).hasSize(expected.length);
        for (int i = 0; i < expected.length; i++) {
            assertThat(series.points().get(i).adjustedClose()).isEqualByComparingTo(expected[i]);
        }
    }

    private static LocalDate day(int number) {
        return LocalDate.of(2026, 11, 1).plusDays(number - 1L);
    }

    private static BigDecimal number(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static Price price(int day, String close) {
        return new Price(day(day), number(close));
    }

    private static CorporateAction split(int day, String from, String to) {
        return action(day, ActionKind.SPLIT, from, to, null);
    }

    private static CorporateAction bonus(int day, String added, String held) {
        return action(day, ActionKind.BONUS, added, held, null);
    }

    private static CorporateAction factored(int day, ActionKind kind, String factor) {
        return action(day, kind, null, null, factor);
    }

    private static CorporateAction action(int day, ActionKind kind, String from, String to, String factor) {
        return new CorporateAction(day, "INE000A01010", day(day), kind, number(from), number(to), null,
                number(factor), "https://example.test/a", Instant.EPOCH, null);
    }
}
