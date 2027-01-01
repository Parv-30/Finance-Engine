package com.financeengine.interestseval;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.interests.api.ActivityKind;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The arithmetic and the made-up data of the evaluation; the evaluation itself is run by a script. */
class MeasuresTest {

    @Test
    void precisionCountsEmptyPlacesAsMisses() {
        assertThat(Measures.precisionAt10(List.of("a", "b", "c"), Set.of("a", "c", "z"))).isEqualTo(0.2);
        List<String> long12 = IntStream.range(0, 12).mapToObj(Integer::toString).toList();
        assertThat(Measures.precisionAt10(long12, Set.copyOf(long12))).isEqualTo(1.0);
    }

    @Test
    void aRandomListIsExpectedToHoldTheLikedShareOfWhatIsLeft() {
        assertThat(Measures.randomPrecision(List.of("a", "b", "c", "d", "e"), Set.of("a", "b"), Set.of("b", "e")))
                .isEqualTo(1.0 / 3);
    }

    @Test
    void percentileIsTheValueThatThatManyDoNotExceed() {
        List<Double> values = IntStream.rangeClosed(1, 200).mapToObj(Double::valueOf).toList();

        assertThat(Measures.percentile(values, 95)).isEqualTo(190.0);
        assertThat(Measures.percentile(values, 50)).isEqualTo(100.0);
        assertThat(Measures.percentile(List.of(7.0), 95)).isEqualTo(7.0);
    }

    @Test
    void aSeedAlwaysMakesTheSameData() {
        assertThat(MadeUpData.tags(new Random(3), 50)).isEqualTo(MadeUpData.tags(new Random(3), 50))
                .isNotEqualTo(MadeUpData.tags(new Random(4), 50))
                .allSatisfy(tags -> assertThat(tags).hasSizeBetween(1, 2).doesNotHaveDuplicates());
        assertThat(MadeUpData.funds(new Random(3), 20)).isEqualTo(MadeUpData.funds(new Random(3), 20)).hasSize(20);
    }

    @Test
    void aSimulatedOwnerHasThreeTastesAndHintsAtOneOfThem() {
        SimulatedOwner owner = new SimulatedOwner(11);

        assertThat(owner.taste()).hasSize(3);
        assertThat(owner.taste()).contains(owner.hint());
        assertThat(new SimulatedOwner(11).taste()).isEqualTo(owner.taste());
    }

    @Test
    void aSimulatedOwnerIsSometimesWrongAboutWhatItLikes() {
        SimulatedOwner owner = new SimulatedOwner(5);
        int wrong = 0;
        for (int i = 0; i < 10_000; i++) {
            ActivityKind kind = owner.actsOn(true);
            assertThat(kind).isIn(ActivityKind.SAVED, ActivityKind.OPENED, ActivityKind.DISMISSED);
            if (kind == ActivityKind.DISMISSED) {
                wrong++;
            }
        }
        assertThat(wrong).isBetween(1800, 2200);
    }
}
