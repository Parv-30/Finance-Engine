package com.financeengine.interests.internal.learn;

import static org.assertj.core.api.Assertions.assertThat;

import com.financeengine.engine.api.Event;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.ItemRef;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Strengths worked out by hand from section 3 of RFC 0008. */
class LearningTest {

    private final Fixture fixture = new Fixture();

    @Test
    void eachSignalHasItsWeightSharedBetweenTheItemsTopics() {
        fixture.service.setHint(List.of("clean-energy"));
        record(ActivityKind.SAVED, fixture.bankRef);
        record(ActivityKind.OPENED, fixture.bankRef);
        record(ActivityKind.DISMISSED, fixture.fundRef);

        learn();

        // banking: 5/2 + 1/2 = 3 for it and 3 against, so 3 x 3/6; technology 5/2 + 1/2 = 3
        assertStrength("clean-energy", "6");
        assertStrength("banking", "1.5");
        assertStrength("technology", "3");
        assertThat(fixture.store.stored).containsOnlyKeys("clean-energy", "banking", "technology");
    }

    @Test
    void aStrengthHalvesEvery45Days() {
        fixture.service.setHint(List.of("clean-energy"));
        fixture.passDays(45);
        learn();
        assertStrength("clean-energy", "3");

        fixture.passDays(45);
        learn();
        assertStrength("clean-energy", "1.5");
    }

    @Test
    void anOlderActionCountsForLess() {
        fixture.service.setHint(List.of("banking"));
        fixture.passDays(90);
        record(ActivityKind.OPENED, fixture.solarRef);

        learn();

        assertStrength("banking", "1.5");
        assertStrength("clean-energy", "1");
    }

    @Test
    void aTopicThatWasOnlyDismissedHasNoStrength() {
        record(ActivityKind.DISMISSED, fixture.solarRef);

        learn();

        assertThat(fixture.store.stored).isEmpty();
    }

    @Test
    void dismissalsLowerATopicButNeverRemoveIt() {
        fixture.service.setHint(List.of("clean-energy"));
        record(ActivityKind.DISMISSED, fixture.solarRef);
        learn();
        // 6 for it and 3 against: 6 x 6/9
        assertStrength("clean-energy", "4");

        // Bank Co's dismissal counts against its own two topics only.
        record(ActivityKind.DISMISSED, fixture.bankRef);
        record(ActivityKind.DISMISSED, fixture.fundRef);
        fixture.passDays(45);
        learn();
        // Both sides fade alike, so the strength halves with them.
        assertStrength("clean-energy", "2");
    }

    @Test
    void anItemIsOpenedOnceADay() {
        record(ActivityKind.OPENED, fixture.solarRef);
        record(ActivityKind.OPENED, fixture.solarRef);
        learn();
        assertStrength("clean-energy", "1");
        assertThat(fixture.events).hasSize(1);
    }

    @Test
    void unsaveAndUndoRemoveTheContribution() {
        record(ActivityKind.UNSAVED, fixture.solarRef);
        assertThat(fixture.events).isEmpty();

        record(ActivityKind.SAVED, fixture.solarRef);
        record(ActivityKind.SAVED, fixture.solarRef);
        record(ActivityKind.DISMISSED, fixture.bankRef);
        learn();
        assertStrength("clean-energy", "5");

        record(ActivityKind.UNSAVED, fixture.solarRef);
        record(ActivityKind.UNDISMISSED, fixture.bankRef);
        record(ActivityKind.OPENED, fixture.bankRef);
        learn();
        assertThat(fixture.store.stored).containsOnlyKeys("banking", "technology");
        assertThat(fixture.events).hasSize(5);
    }

    @Test
    void aShortlistSharesThreeBetweenTheCompaniesThatPassed() {
        Event event = shortlistEvent(fixture.solar, fixture.bank, fixture.untagged);

        fixture.shortlisted.handle(event);
        learn();

        // 1 each: clean energy 1, banking and technology a half; the untagged company's share is lost
        assertStrength("clean-energy", "1");
        assertStrength("banking", "0.5");
        assertStrength("technology", "0.5");
    }

    @Test
    void anEventDeliveredTwiceCountsOnce() {
        Event event = shortlistEvent(fixture.solar);

        fixture.shortlisted.handle(event);
        fixture.shortlisted.handle(event);
        learn();
        learn();

        assertStrength("clean-energy", "3");
        assertThat(fixture.store.log).hasSize(1);
        assertThat(fixture.events).containsExactly(new NewEvent("interests.changed", 1, "owner", "{}"));
        assertThat(fixture.store.revision).isEqualTo(2);
    }

    @Test
    void theOrderOfEventsDoesNotMatter() {
        Event first = shortlistEvent(fixture.solar);
        fixture.passDays(45);
        Event second = shortlistEvent(fixture.solar);

        fixture.shortlisted.handle(second);
        learn();
        fixture.shortlisted.handle(first);
        learn();

        assertStrength("clean-energy", "4.5");
    }

    @Test
    void anEventFromBeforeAResetIsIgnored() {
        Event old = shortlistEvent(fixture.solar);
        fixture.passDays(1);
        fixture.service.reset();

        fixture.shortlisted.handle(old);

        assertThat(fixture.store.log).isEmpty();
        assertThat(fixture.events).isEmpty();
        fixture.shortlisted.handle(shortlistEvent(fixture.solar));
        assertThat(fixture.store.log).hasSize(1);
    }

    @Test
    void aHintOrTagOfATopicNoLongerThereCountsForNothing() {
        fixture.service.setHint(List.of("banking"));
        fixture.store.add(com.financeengine.interests.internal.activity.Activity.hint(
                "gone", fixture.now, java.time.LocalDate.of(2027, 1, 1)));

        learn();

        assertThat(fixture.store.stored).containsOnlyKeys("banking");
    }

    @Test
    void theHandlersNameTheirEvents() {
        assertThat(fixture.learn.consumerName()).isEqualTo("interests.learn");
        assertThat(fixture.learn.eventType()).isEqualTo("interests.changed");
        assertThat(fixture.learn.eventVersion()).isEqualTo(1);
        assertThat(fixture.shortlisted.consumerName()).isEqualTo("interests.shortlisted");
        assertThat(fixture.shortlisted.eventType()).isEqualTo("research.shortlist-saved");
        assertThat(fixture.shortlisted.eventVersion()).isEqualTo(1);
    }

    private Event shortlistEvent(UUID... passed) {
        UUID id = fixture.saveShortlist(passed);
        return new Event(UUID.randomUUID(), "research.shortlist-saved", 1, id.toString(),
                "{\"shortlistId\":\"" + id + "\"}", "trace", fixture.now);
    }

    private void record(ActivityKind kind, ItemRef item) {
        fixture.service.record(kind, item);
    }

    private void learn() {
        fixture.learn.handle(new Event(UUID.randomUUID(), "interests.changed", 1, "owner", "{}", "trace",
                fixture.now));
    }

    private void assertStrength(String topic, String expected) {
        assertThat(fixture.store.stored.get(topic)).isEqualByComparingTo(new BigDecimal(expected));
    }
}
