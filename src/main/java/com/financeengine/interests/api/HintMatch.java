package com.financeengine.interests.api;

import java.util.List;

/** @param topics slugs, for the owner to confirm */
public record HintMatch(List<String> topics, MatchedBy matchedBy) {

    public HintMatch {
        topics = List.copyOf(topics);
    }
}
