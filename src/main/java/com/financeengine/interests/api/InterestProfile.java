package com.financeengine.interests.api;

import java.util.List;

/**
 * What the app knows of the owner's interests.
 *
 * @param topics every topic there is
 * @param learned the topics of interest
 */
public record InterestProfile(List<Topic> topics, List<LearnedTopic> learned, List<InterestItem> saved,
        List<InterestItem> dismissed, GraphStatus graph) {

    public InterestProfile {
        topics = List.copyOf(topics);
        learned = List.copyOf(learned);
        saved = List.copyOf(saved);
        dismissed = List.copyOf(dismissed);
    }
}
