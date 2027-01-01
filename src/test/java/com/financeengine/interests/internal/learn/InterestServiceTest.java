package com.financeengine.interests.internal.learn;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.financeengine.engine.api.NewEvent;
import com.financeengine.interests.api.ActivityKind;
import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.HintMatch;
import com.financeengine.interests.api.InterestItem;
import com.financeengine.interests.api.InterestProfile;
import com.financeengine.interests.api.InvalidInterestException;
import com.financeengine.interests.api.ItemNotFoundException;
import com.financeengine.interests.api.ItemRef;
import com.financeengine.interests.api.ItemType;
import com.financeengine.interests.api.LearnedTopic;
import com.financeengine.interests.api.MatchedBy;
import com.financeengine.interests.api.Signal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class InterestServiceTest {

    private final Fixture fixture = new Fixture();
    private final InterestService service = fixture.service;

    @Test
    void theProfileShowsStrengthsSharesAndTheCountsBehindThem() {
        service.setHint(List.of("clean-energy", "banking"));
        service.record(ActivityKind.OPENED, fixture.solarRef);
        fixture.passDays(1);
        service.record(ActivityKind.OPENED, fixture.solarRef);
        fixture.passDays(-1);
        service.record(ActivityKind.SAVED, fixture.bankRef);

        InterestProfile profile = service.profile();

        // clean energy 6 + 1 + 1 = 8, banking 6 + 2.5 = 8.5, technology 2.5; 19 in all
        assertThat(profile.learned()).extracting(LearnedTopic::topic)
                .containsExactly("banking", "clean-energy", "technology");
        assertThat(profile.learned().get(1).strength()).isEqualByComparingTo("8");
        assertThat(profile.learned().get(1).share()).isEqualByComparingTo("0.421052631579");
        assertThat(profile.learned().get(1).counts()).isEqualTo(Map.of(Signal.HINT, 1, Signal.OPEN, 2));
        assertThat(profile.learned().get(0).counts()).isEqualTo(Map.of(Signal.HINT, 1, Signal.SAVE, 1));
        assertThat(profile.topics()).isEqualTo(fixture.catalogue.topics());
        assertThat(profile.graph().state()).isEqualTo(GraphState.OFF);
        assertThat(profile.graph().lastSynced()).isEmpty();
    }

    @Test
    void savedAndDismissedItemsAreListedUntilUndone() {
        service.record(ActivityKind.SAVED, fixture.untaggedRef);
        service.record(ActivityKind.DISMISSED, fixture.fundRef);

        assertThat(service.profile().saved()).containsExactly(
                new InterestItem(fixture.untaggedRef, "Company " + fixture.untagged));
        assertThat(service.profile().dismissed()).containsExactly(
                new InterestItem(fixture.fundRef, "Made Up Bank Fund"));

        service.record(ActivityKind.UNSAVED, fixture.untaggedRef);
        service.record(ActivityKind.UNDISMISSED, fixture.fundRef);

        assertThat(service.profile().saved()).isEmpty();
        assertThat(service.profile().dismissed()).isEmpty();
    }

    @Test
    void aNewHintReplacesTheEarlierOne() {
        service.setHint(List.of("banking"));
        service.setHint(List.of("defence", "defence"));

        assertThat(service.profile().learned()).extracting(LearnedTopic::topic).containsExactly("defence");
        assertThat(fixture.store.log).hasSize(1);
    }

    @Test
    void aHintHasOneToFiveKnownTopics() {
        for (List<String> bad : Arrays.asList(null, List.<String>of(), List.of("nonsense"),
                Arrays.asList((String) null), List.of("banking", "telecom", "defence", "chemicals",
                        "technology", "agriculture"))) {
            assertThatThrownBy(() -> service.setHint(bad)).isInstanceOf(InvalidInterestException.class);
        }
        assertThat(fixture.store.log).isEmpty();
        assertThat(fixture.events).isEmpty();
    }

    @Test
    void anUnknownItemIsNotRecorded() {
        for (ItemRef unknown : List.of(new ItemRef(ItemType.COMPANY, UUID.randomUUID().toString()),
                new ItemRef(ItemType.COMPANY, "not-a-uuid"), new ItemRef(ItemType.FUND, "999"),
                new ItemRef(ItemType.FUND, "abc"))) {
            assertThatThrownBy(() -> service.record(ActivityKind.OPENED, unknown))
                    .isInstanceOf(ItemNotFoundException.class)
                    .hasMessageNotContaining(unknown.id());
        }
        assertThatThrownBy(() -> service.record(null, fixture.solarRef))
                .isInstanceOf(InvalidInterestException.class);
        assertThatThrownBy(() -> service.record(ActivityKind.OPENED, null))
                .isInstanceOf(InvalidInterestException.class);
        assertThat(fixture.store.log).isEmpty();
    }

    @Test
    void oneItemWrittenTwoWaysIsOneItem() {
        service.record(ActivityKind.OPENED, fixture.fundRef);
        service.record(ActivityKind.OPENED, new ItemRef(ItemType.FUND, "0100"));

        assertThat(fixture.store.log).hasSize(1);
    }

    @Test
    void resetErasesEverythingLearned() {
        service.setHint(List.of("banking"));
        service.record(ActivityKind.SAVED, fixture.solarRef);

        service.reset();

        assertThat(fixture.store.log).isEmpty();
        assertThat(fixture.store.stored).isEmpty();
        assertThat(fixture.store.resetAt).isEqualTo(fixture.now);
        assertThat(service.profile().learned()).isEmpty();
        assertThat(service.profile().saved()).isEmpty();
    }

    @Test
    void matchingIsLeftToTheMatcher() {
        HintMatch match = new HintMatch(List.of("banking"), MatchedBy.WORDS);
        when(fixture.matcher.match("banks", true)).thenReturn(match);

        assertThat(service.match("banks", true)).isSameAs(match);
        assertThat(fixture.store.log).isEmpty();
        assertThat(fixture.events).isEmpty();
    }

    @Test
    void neitherEventsNorLogsSayWhatTheOwnerDid() {
        Logger root = (Logger) LoggerFactory.getLogger("com.financeengine.interests");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            service.setHint(List.of("banking"));
            service.record(ActivityKind.SAVED, fixture.solarRef);
            fixture.store.add(com.financeengine.interests.internal.activity.Activity.hint(
                    "secret-topic", fixture.now, java.time.LocalDate.of(2027, 1, 1)));
            service.profile();

            assertThat(fixture.events).hasSize(2)
                    .containsOnly(new NewEvent("interests.changed", 1, "owner", "{}"));
            assertThat(appender.list).isNotEmpty().extracting(ILoggingEvent::getFormattedMessage)
                    .noneMatch(line -> line.contains("secret-topic") || line.contains("banking")
                            || line.contains(fixture.solar.toString()));
        } finally {
            root.detachAppender(appender);
        }
    }
}
