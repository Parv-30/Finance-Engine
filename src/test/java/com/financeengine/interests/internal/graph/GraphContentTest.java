package com.financeengine.interests.internal.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.Map;
import org.junit.jupiter.api.Test;

class GraphContentTest {

    private final Sample sample = new Sample();

    @Test
    void theHashDoesNotDependOnTheOrderOfTheItems() {
        String before = sample.content().hash();

        Collections.reverse(sample.companies);

        assertThat(sample.content().hash()).isEqualTo(before);
    }

    @Test
    void theHashFollowsNamesTagsAndStrengths() {
        String before = sample.content().hash();

        sample.companies.set(0, Sample.company("a", "Renamed", "clean-energy"));
        String renamed = sample.content().hash();
        sample.strengths = Map.of("clean-energy", BigDecimal.ONE);

        assertThat(renamed).isNotEqualTo(before);
        assertThat(sample.content().hash()).isNotEqualTo(renamed);
    }

    @Test
    void anInterestInATopicThatIsGoneIsLeftOut() {
        String before = sample.content().hash();

        sample.strengths = Map.of("clean-energy", new BigDecimal("6"), "banking", new BigDecimal("2"),
                "no-longer-a-topic", BigDecimal.TEN);

        assertThat(sample.content().hash()).isEqualTo(before);
    }
}
