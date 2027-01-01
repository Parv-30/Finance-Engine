package com.financeengine.interests.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ContractsTest {

    @Test
    void listsAndCountsCannotBeChangedFromOutside() {
        List<String> topics = new ArrayList<>(List.of("banking"));
        Map<Signal, Integer> counts = new HashMap<>(Map.of(Signal.OPEN, 3));
        List<PathStep> path = new ArrayList<>(List.of(new PathStep(PathKind.INTEREST, "Banking")));

        HintMatch match = new HintMatch(topics, MatchedBy.WORDS);
        LearnedTopic learned = new LearnedTopic("banking", BigDecimal.ONE, BigDecimal.ONE, counts);
        Suggestion suggestion = new Suggestion(
                new ItemRef(ItemType.FUND, "100"), "A fund", BigDecimal.ONE, "reason", path);
        List<Suggestion> items = new ArrayList<>(List.of(suggestion));
        SuggestionList list = new SuggestionList(SuggestionMethod.SIMPLE, 0, true, items);
        items.clear();
        topics.clear();
        counts.clear();
        path.clear();

        assertThat(match.topics()).containsExactly("banking");
        assertThat(learned.counts()).containsExactly(Map.entry(Signal.OPEN, 3));
        assertThat(suggestion.path()).hasSize(1);
        assertThat(list.items()).containsExactly(suggestion);
    }

    @Test
    void theNamesSentOverHttpAreThoseOfTheRfc() {
        assertThat(ItemType.values()).extracting(Enum::name).containsExactly("COMPANY", "FUND");
        assertThat(ActivityKind.values()).extracting(Enum::name)
                .containsExactly("OPENED", "SAVED", "UNSAVED", "DISMISSED", "UNDISMISSED");
        assertThat(GraphState.values()).extracting(Enum::name)
                .containsExactly("OFF", "UNAVAILABLE", "BEHIND", "IN_SYNC");
        assertThat(MatchedBy.values()).extracting(Enum::name).containsExactly("WORDS", "MODEL");
        assertThat(SuggestionMethod.values()).extracting(Enum::name).containsExactly("GRAPH", "SIMPLE");
    }
}
