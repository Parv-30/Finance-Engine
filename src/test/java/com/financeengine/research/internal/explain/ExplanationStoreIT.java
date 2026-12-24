package com.financeengine.research.internal.explain;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.research.api.Explanation;
import com.financeengine.support.DatabaseTest;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@DatabaseTest
class ExplanationStoreIT {

    @Autowired
    private ExplanationStore store;

    private static Explanation explanation(UUID company, String text, String at) {
        return new Explanation(company, LocalDate.of(2026, 6, 30), text, "made-up-model",
                Instant.parse(at), false);
    }

    @Test
    void theNewestIsReadBackAndARepeatedStepAddsNothing() {
        UUID company = UUID.randomUUID();
        Explanation first = explanation(company, "first", "2026-06-30T10:00:00Z");
        Explanation second = explanation(company, "second", "2026-06-30T11:00:00Z");

        store.save(first, "one", "1");
        store.save(second, "two", "1");
        store.save(explanation(company, "again", "2026-06-30T12:00:00Z"), "two", "1");

        assertThat(store.latest(company))
                .contains(new ExplanationStore.Stored(second, "two"));
        assertThat(store.latest(UUID.randomUUID())).isEmpty();
    }

    @Test
    void anExplanationWrittenAgainAfterAnotherReplacedItBecomesTheNewest() {
        UUID company = UUID.randomUUID();
        store.save(explanation(company, "first", "2026-06-30T10:00:00Z"), "one", "1");
        store.save(explanation(company, "second", "2026-06-30T11:00:00Z"), "two", "1");
        Explanation again = explanation(company, "again", "2026-06-30T12:00:00Z");

        store.save(again, "one", "1");

        assertThat(store.latest(company))
                .contains(new ExplanationStore.Stored(again, "one"));
        assertThat(store.newestForOtherFacts(company, "one"))
                .contains(Instant.parse("2026-06-30T11:00:00Z"));
        assertThat(store.newestForOtherFacts(UUID.randomUUID(), "one")).isEmpty();
    }
}
