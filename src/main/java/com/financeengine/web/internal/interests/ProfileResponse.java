package com.financeengine.web.internal.interests;

import com.financeengine.interests.api.GraphState;
import com.financeengine.interests.api.InterestProfile;
import com.financeengine.interests.api.LearnedTopic;
import com.financeengine.interests.api.Signal;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Decimals are strings. */
record ProfileResponse(List<TopicResponse> topics, List<LearnedResponse> learned, List<ItemResponse> saved,
        List<ItemResponse> dismissed, GraphResponse graph) {

    record TopicResponse(String slug, String name) {
    }

    record LearnedResponse(String topic, String strength, String share, Map<Signal, Integer> counts) {

        static LearnedResponse of(LearnedTopic learned) {
            // In the order of the signals, so the same profile is always the same text.
            Map<Signal, Integer> counts = new EnumMap<>(Signal.class);
            counts.putAll(learned.counts());
            return new LearnedResponse(learned.topic(), learned.strength().toPlainString(),
                    learned.share().toPlainString(), counts);
        }
    }

    /** @param lastSynced null if never */
    record GraphResponse(GraphState state, Instant lastSynced) {
    }

    static ProfileResponse of(InterestProfile profile) {
        return new ProfileResponse(
                profile.topics().stream().map(topic -> new TopicResponse(topic.slug(), topic.name())).toList(),
                profile.learned().stream().map(LearnedResponse::of).toList(),
                profile.saved().stream().map(ItemResponse::of).toList(),
                profile.dismissed().stream().map(ItemResponse::of).toList(),
                new GraphResponse(profile.graph().state(), profile.graph().lastSynced().orElse(null)));
    }
}
